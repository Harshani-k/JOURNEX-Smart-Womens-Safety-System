"""
JOURNEX – Emergency Escalation & SOS Management Service
Phase 8: SOS & Multi-Level Emergency Alert Escalation

Handles emergency event lifecycle, multi-level alert escalation across trusted contacts,
provider integration, delivery status tracking, and cancellation safeguards.
"""

import logging
import os
from datetime import datetime, timezone
from app.extensions import db
from app.models.user import User
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.models.trusted_contact import TrustedContact
from app.models.risk_analysis import RiskAnalysis
from app.models.emergency_event import EmergencyEvent, VALID_TRIGGER_TYPES, VALID_EMERGENCY_STATUSES
from app.models.emergency_alert_dispatch import EmergencyAlertDispatch
from app.services.alert_provider import get_alert_provider
from app.utils.exceptions import NotFoundException, ForbiddenException, ConflictException, BadRequestException

logger = logging.getLogger(__name__)

class EmergencyService:

    @staticmethod
    def create_emergency_event(
        user_id: int,
        journey_id: int | None = None,
        trigger_type: str = "MANUAL_SOS",
        latitude: float | None = None,
        longitude: float | None = None,
        accuracy: float | None = None,
        location_address: str | None = None,
        client_action_id: str | None = None
    ) -> EmergencyEvent:
        """
        Trigger a new emergency event with initial Level 1 dispatch to primary contacts.
        Guarantees idempotency via client_action_id.
        """
        if trigger_type not in VALID_TRIGGER_TYPES:
            raise BadRequestException(f"Invalid trigger_type: '{trigger_type}'. Must be one of {VALID_TRIGGER_TYPES}.")

        user = User.query.filter_by(id=user_id).first()
        if not user:
            raise NotFoundException("User not found.")

        # Idempotency check
        if client_action_id:
            existing = EmergencyEvent.query.filter_by(client_action_id=client_action_id).first()
            if existing:
                if existing.user_id != user_id:
                    raise ForbiddenException("Action ID belongs to another user.")
                return existing

        # Validate journey if specified
        risk_analysis_id = None
        if journey_id is not None:
            journey = Journey.query.filter_by(id=journey_id).first()
            if not journey:
                raise NotFoundException("Journey not found.")
            if journey.user_id != user_id:
                raise ForbiddenException("You do not have permission to trigger SOS for this journey.")

            # Grab latest risk analysis
            latest_risk = RiskAnalysis.query.filter_by(journey_id=journey_id).order_by(RiskAnalysis.analyzed_at.desc()).first()
            if latest_risk:
                risk_analysis_id = latest_risk.id

            # Fallback coordinates from journey locations if not explicitly supplied
            if latitude is None or longitude is None:
                latest_loc = JourneyLocation.query.filter_by(journey_id=journey_id).order_by(JourneyLocation.recorded_at.desc()).first()
                if latest_loc:
                    latitude = latest_loc.latitude
                    longitude = latest_loc.longitude
                    accuracy = latest_loc.accuracy

        now_utc = datetime.now(timezone.utc)

        event = EmergencyEvent(
            journey_id=journey_id,
            user_id=user_id,
            trigger_type=trigger_type,
            status="ACTIVE",
            trigger_timestamp=now_utc,
            latitude=latitude,
            longitude=longitude,
            accuracy=accuracy,
            location_address=location_address or "Location coordinates recorded",
            risk_analysis_id=risk_analysis_id,
            current_escalation_level=1,
            max_escalation_level=3,
            client_action_id=client_action_id
        )

        db.session.add(event)
        db.session.flush()

        # Execute Level 1 Dispatch
        EmergencyService._dispatch_escalation_level(event, user, target_level=1)
        db.session.commit()

        logger.warning(f"[EmergencyService] SOS Triggered: event_id={event.id}, user_id={user_id}, type={trigger_type}")
        return event

    @staticmethod
    def escalate_emergency_event(event_id: int, user_id: int, target_level: int | None = None) -> EmergencyEvent:
        """
        Escalate an active emergency event to the next escalation level (notifying secondary/remaining contacts).
        Prevents duplicate dispatches and rejects escalation on cancelled events.
        """
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to escalate this emergency event.")

        if event.status != "ACTIVE":
            raise ConflictException(f"Cannot escalate an emergency event with status '{event.status}'.")

        current_level = event.current_escalation_level
        next_level = target_level if target_level is not None else current_level + 1

        if next_level > event.max_escalation_level:
            # Already at maximum escalation tier, idempotent return
            return event

        if next_level <= current_level:
            return event

        event.current_escalation_level = next_level
        user = User.query.filter_by(id=user_id).first()
        EmergencyService._dispatch_escalation_level(event, user, target_level=next_level)
        db.session.commit()

        logger.warning(f"[EmergencyService] Escalated event_id={event.id} to Level {next_level}")
        return event

    @staticmethod
    def auto_escalate_overdue_events(
        escalation_interval_seconds: int = 180,
        now_utc: datetime | None = None
    ) -> int:
        """
        Automatically escalate ACTIVE emergencies that have remained unacknowledged
        past (escalation_interval_seconds * current_escalation_level).
        Returns the number of events escalated.
        """
        now = now_utc or datetime.now(timezone.utc)
        if now.tzinfo is None:
            now = now.replace(tzinfo=timezone.utc)

        active_events = EmergencyEvent.query.filter(
            EmergencyEvent.status == "ACTIVE",
            EmergencyEvent.current_escalation_level < EmergencyEvent.max_escalation_level
        ).all()

        escalated_count = 0
        for ev in active_events:
            trig = ev.trigger_timestamp
            if not trig:
                continue
            if trig.tzinfo is None:
                trig = trig.replace(tzinfo=timezone.utc)
            elapsed_seconds = (now - trig).total_seconds()
            required_seconds = escalation_interval_seconds * max(1, ev.current_escalation_level)
            if elapsed_seconds >= required_seconds:
                EmergencyService.escalate_emergency_event(
                    event_id=ev.id,
                    user_id=ev.user_id,
                    target_level=ev.current_escalation_level + 1
                )
                escalated_count += 1
        return escalated_count

    @staticmethod
    def cancel_emergency_event(event_id: int, user_id: int, cancellation_reason: str | None = None) -> EmergencyEvent:
        """
        Cancel an active emergency event and broadcast cancellation update to notified contacts.
        """
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to cancel this emergency event.")

        if event.status == "CANCELLED":
            return event

        now_utc = datetime.now(timezone.utc)
        event.status = "CANCELLED"
        event.cancellation_timestamp = now_utc
        event.cancellation_reason = cancellation_reason or "Cancelled by user"

        # Cancel any pending dispatches
        pending_dispatches = EmergencyAlertDispatch.query.filter_by(
            emergency_event_id=event.id,
            status="PENDING"
        ).all()
        for d in pending_dispatches:
            d.status = "FAILED"
            d.error_message = "Event cancelled before delivery."

        # Send cancellation update to contacts who received earlier alerts
        user = User.query.filter_by(id=user_id).first()
        delivered_dispatches = EmergencyAlertDispatch.query.filter(
            EmergencyAlertDispatch.emergency_event_id == event.id,
            EmergencyAlertDispatch.status.in_(["SENT", "DELIVERED", "DELIVERY_CONFIRMED", "MOCK_LOGGED"])
        ).all()

        provider = get_alert_provider()
        user_name = user.full_name if user else "Traveler"
        cancel_msg = f"JOURNEX UPDATE: The SOS alert initiated by {user_name} has been CANCELLED. Traveler confirmed safe."

        for d in delivered_dispatches:
            provider.send_sms(d.contact_phone, cancel_msg)

        db.session.commit()
        logger.info(f"[EmergencyService] Cancelled event_id={event.id}: {event.cancellation_reason}")
        return event

    @staticmethod
    def resolve_emergency_event(event_id: int, user_id: int) -> EmergencyEvent:
        """Mark an emergency event as safely resolved."""
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to resolve this emergency event.")

        event.status = "RESOLVED"
        db.session.commit()
        return event

    @staticmethod
    def get_emergency_event(event_id: int, user_id: int) -> dict:
        """Retrieve emergency event details including dispatch history."""
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to view this emergency event.")

        provider = get_alert_provider()
        data = event.to_dict()
        dispatches = EmergencyAlertDispatch.query.filter_by(emergency_event_id=event.id).all()
        data["dispatches"] = [d.to_dict() for d in dispatches]
        data["provider_mode"] = getattr(provider, "provider_name", "MOCK")
        data["real_sms_enabled"] = not getattr(provider, "is_mock", True)
        data["live_tracking_url"] = EmergencyService._build_live_tracking_url(event.journey_id, user_id)
        return data

    @staticmethod
    def _build_live_tracking_url(journey_id: int | None, user_id: int) -> str | None:
        if not journey_id:
            return None
        try:
            from app.routes.tracking import generate_tracking_token
            token = generate_tracking_token(journey_id, user_id)
            base_url = os.getenv(
                "PUBLIC_BASE_URL",
                "https://journex-smart-womens-safety-system.onrender.com",
            ).strip().rstrip("/")
            return f"{base_url}/track/{token}"
        except Exception as exc:
            logger.warning("[EmergencyService] Unable to generate live tracking URL: %s", exc)
            return None

    @staticmethod
    def get_delivery_status(event_id: int, user_id: int) -> dict:
        """Retrieve delivery status summary for all alerts in an emergency event."""
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to view delivery status for this event.")

        provider = get_alert_provider()
        dispatches = EmergencyAlertDispatch.query.filter_by(emergency_event_id=event.id).all()
        return {
            "emergency_event_id": event.id,
            "status": event.status,
            "current_escalation_level": event.current_escalation_level,
            "provider_mode": getattr(provider, "provider_name", "MOCK"),
            "real_sms_enabled": not getattr(provider, "is_mock", True),
            "total_dispatches": len(dispatches),
            "dispatches": [d.to_dict() for d in dispatches]
        }

    @staticmethod
    def list_user_emergency_events(user_id: int, page: int = 1, per_page: int = 10) -> dict:
        """List paginated emergency events for authenticated user."""
        query = EmergencyEvent.query.filter_by(user_id=user_id).order_by(EmergencyEvent.trigger_timestamp.desc())
        total = query.count()
        events = query.offset((page - 1) * per_page).limit(per_page).all()
        return {
            "events": [e.to_dict() for e in events],
            "page": page,
            "per_page": per_page,
            "total": total
        }

    # --- Internal Escalation Logic ---

    @staticmethod
    def _dispatch_escalation_level(event: EmergencyEvent, user: User, target_level: int):
        """
        Dispatch alerts for a specific escalation level.
        Level 1: Primary contact(s) (is_primary=True or priority=1)
        Level 2: Secondary contact (priority=2)
        Level 3: All remaining trusted contacts (priority>=3)
        """
        contacts = TrustedContact.query.filter_by(user_id=user.id).order_by(TrustedContact.priority.asc()).all()
        if not contacts:
            logger.warning(f"[EmergencyService] No trusted contacts configured for user {user.id}")
            return

        # Determine target contacts for this escalation tier
        target_contacts = []
        if target_level == 1:
            target_contacts = [c for c in contacts if c.is_primary or c.priority == 1]
            if not target_contacts and contacts:
                target_contacts = [contacts[0]]
        elif target_level == 2:
            target_contacts = [c for c in contacts if c.priority == 2]
        else: # Level 3
            target_contacts = [c for c in contacts if c.priority >= 3]

        if not target_contacts:
            # If no contacts defined specifically for Level 2 or 3, find un-notified contacts
            already_notified_ids = {
                d.contact_id for d in EmergencyAlertDispatch.query.filter_by(emergency_event_id=event.id).all()
            }
            target_contacts = [c for c in contacts if c.id not in already_notified_ids]

        provider = get_alert_provider()
        user_name = user.full_name or "Traveler"
        
        # Real GPS Coordinates formatting with Google Maps link (never fabricated)
        if event.latitude is not None and event.longitude is not None:
            maps_link = f"https://maps.google.com/?q={event.latitude:.5f},{event.longitude:.5f}"
            loc_text = f"Last known location: {maps_link}"
            if event.location_address:
                loc_text += f" ({event.location_address})"
        else:
            maps_link = "Unavailable"
            loc_text = "Last known location: Location coordinates unavailable"

        time_str = event.trigger_timestamp.strftime("%Y-%m-%d %H:%M:%S UTC") if event.trigger_timestamp else "Recent"
        user_contact = user.phone_number or "the traveler"
        live_track_url = EmergencyService._build_live_tracking_url(event.journey_id, user.id)
        track_part = f" Live Track: {live_track_url}." if live_track_url else ""

        # Standardized emergency message
        sos_msg = (
            f"JOURNEX EMERGENCY ALERT: An SOS ({event.trigger_type}) has been triggered by {user_name}. "
            f"{loc_text}.{track_part} Time: {time_str}. Please contact the user immediately at {user_contact}."
        )

        template_vars = {
            "name": user_name,
            "trigger_type": event.trigger_type,
            "location_url": maps_link,
            "time": time_str,
            "user_phone": user_contact
        }

        now_utc = datetime.now(timezone.utc)

        for contact in target_contacts:
            # Check if this contact was already dispatched at this level (duplicate prevention)
            existing_dispatch = EmergencyAlertDispatch.query.filter_by(
                emergency_event_id=event.id,
                contact_id=contact.id,
                escalation_level=target_level
            ).first()
            if existing_dispatch:
                continue

            # Validate recipient phone number format (at least 10 digits)
            raw_phone = contact.phone_number or ""
            digits_only = [ch for ch in raw_phone if ch.isdigit()]
            if len(digits_only) < 10:
                logger.warning(
                    "[EmergencyService] Contact phone format invalid: %s (contact_id=%s)",
                    raw_phone, contact.id
                )
                dispatch = EmergencyAlertDispatch(
                    emergency_event_id=event.id,
                    contact_id=contact.id,
                    contact_name=contact.contact_name,
                    contact_phone=raw_phone,
                    escalation_level=target_level,
                    channel="SMS",
                    status="DELIVERY_FAILED",
                    provider_message_id=None,
                    message_content=sos_msg,
                    error_message="Invalid recipient phone number format.",
                    sent_at=None,
                    delivered_at=None
                )
                db.session.add(dispatch)
                continue

            # Dispatch via configured provider with timeout protection
            dispatch_res = provider.send_sms(contact.phone_number, sos_msg, template_vars)

            # Map status - never record sent_at / delivered_at as cellular delivery for MOCK
            final_status = dispatch_res.get("status", "FAILED")
            is_mock = bool(dispatch_res.get("is_mock", False))

            dispatch = EmergencyAlertDispatch(
                emergency_event_id=event.id,
                contact_id=contact.id,
                contact_name=contact.contact_name,
                contact_phone=contact.phone_number,
                escalation_level=target_level,
                channel="SMS",
                status=final_status,
                provider_message_id=dispatch_res.get("provider_message_id"),
                message_content=sos_msg,
                error_message=dispatch_res.get("error"),
                sent_at=now_utc if (not is_mock and final_status in ("SENT", "DELIVERED", "DELIVERY_CONFIRMED", "DELIVERY_ATTEMPTED")) else None,
                delivered_at=now_utc if (not is_mock and final_status in ("DELIVERED", "DELIVERY_CONFIRMED")) else None
            )
            db.session.add(dispatch)

    @staticmethod
    def process_delivery_webhook(payload: dict, secret_token: str | None = None) -> dict:
        """
        Process delivery receipts from MSG91 or external carrier webhooks.
        Validates webhook authorization and performs idempotent state updates.
        """
        import hmac
        import os
        expected_secret = os.getenv("MSG91_WEBHOOK_SECRET", "").strip()
        if not expected_secret:
            logger.error("[EmergencyService] Webhook rejected: MSG91_WEBHOOK_SECRET is not configured.")
            raise ForbiddenException("Webhook authentication is not configured.")
        if not secret_token or not hmac.compare_digest(str(secret_token), expected_secret):
            raise ForbiddenException("Invalid webhook authentication token.")

        request_id = payload.get("request_id") or payload.get("requestId") or payload.get("message_id")
        if not request_id:
            raise BadRequestException("Missing provider message identifier in webhook payload.")

        status_str = str(payload.get("status", "")).strip().lower()
        now_utc = datetime.now(timezone.utc)

        dispatch = EmergencyAlertDispatch.query.filter_by(provider_message_id=str(request_id)).first()
        if not dispatch:
            logger.warning("[EmergencyService] Webhook received for unknown message ID: %s", request_id)
            return {"updated": False, "reason": "Message ID not found."}

        # Idempotency check: if already confirmed, do not update timestamps
        if dispatch.status == "DELIVERY_CONFIRMED" and status_str in ("delivered", "success"):
            return {"updated": False, "reason": "Already confirmed delivered (idempotent)."}

        if status_str in ("delivered", "success"):
            dispatch.status = "DELIVERY_CONFIRMED"
            dispatch.delivered_at = now_utc
            dispatch.error_message = None
        elif status_str in ("failed", "rejected", "undelivered", "expired"):
            dispatch.status = "DELIVERY_FAILED"
            dispatch.error_message = payload.get("reason") or f"Gateway status: {status_str}"

        db.session.commit()
        logger.info("[EmergencyService] Webhook updated dispatch %d to %s", dispatch.id, dispatch.status)
        return {"updated": True, "dispatch_id": dispatch.id, "status": dispatch.status}

    @staticmethod
    def retry_failed_dispatches(event_id: int, user_id: int) -> dict:
        """
        Retry alert dispatches for contacts whose previous delivery failed.
        Enforces max_retries and prevents duplicate dispatch on active or already delivered alerts.
        """
        event = EmergencyEvent.query.filter_by(id=event_id).first()
        if not event:
            raise NotFoundException("Emergency event not found.")

        if event.user_id != user_id:
            raise ForbiddenException("You do not have permission to retry dispatches for this event.")

        if event.status != "ACTIVE":
            raise ConflictException(f"Cannot retry dispatches on an event with status '{event.status}'.")

        failed_dispatches = EmergencyAlertDispatch.query.filter(
            EmergencyAlertDispatch.emergency_event_id == event.id,
            EmergencyAlertDispatch.status.in_(["FAILED", "DELIVERY_FAILED"])
        ).all()

        if not failed_dispatches:
            return {"retried_count": 0, "message": "No failed dispatches eligible for retry."}

        provider = get_alert_provider()
        now_utc = datetime.now(timezone.utc)
        retried = 0

        for d in failed_dispatches:
            if d.retry_count >= d.max_retries:
                logger.warning("[EmergencyService] Dispatch %d has reached max retries (%d)", d.id, d.max_retries)
                continue

            d.retry_count += 1
            dispatch_res = provider.send_sms(d.contact_phone, d.message_content)
            final_status = dispatch_res.get("status", "FAILED")
            is_mock = bool(dispatch_res.get("is_mock", False))

            d.status = final_status
            d.provider_message_id = dispatch_res.get("provider_message_id")
            d.error_message = dispatch_res.get("error")
            if not is_mock and final_status in ("SENT", "DELIVERED", "DELIVERY_CONFIRMED", "DELIVERY_ATTEMPTED"):
                d.sent_at = now_utc
            if not is_mock and final_status in ("DELIVERED", "DELIVERY_CONFIRMED"):
                d.delivered_at = now_utc

            retried += 1

        db.session.commit()
        return {"retried_count": retried, "event_id": event.id}
