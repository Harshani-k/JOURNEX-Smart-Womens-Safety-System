import logging
from datetime import datetime, timezone
from typing import Dict, Any, List, Optional
from app.extensions import db
from app.models.trusted_contact import TrustedContact
from app.models.user import User
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.models.checkin import CheckIn
from app.models.safety_event import SafetyEvent
from app.models.emergency_event import EmergencyEvent
from app.models.risk_analysis import RiskAnalysis
from app.services.delay_service import JourneyDelayService
from app.utils.exceptions import ForbiddenException, NotFoundException, BadRequestException
from app.services.contact_service import ContactService

logger = logging.getLogger(__name__)

class ParentService:
    """Service providing Parent Dashboard aggregation and linked journey monitoring."""

    @staticmethod
    def get_linked_users(parent_id: int) -> List[Dict[str, Any]]:
        """List all users who have authorized this parent via TrustedContact relationship."""
        contacts = (
            TrustedContact.query.filter_by(parent_user_id=parent_id)
            .filter(TrustedContact.consent_status.in_(["ACCEPTED", "VERIFIED", "ACTIVE"]))
            .all()
        )

        results = []
        for c in contacts:
            user = c.user
            if not user:
                continue
            results.append({
                "contact_id": c.id,
                "user_id": user.id,
                "full_name": user.full_name,
                "phone_number": user.phone_number,
                "relationship": c.relationship,
                "is_primary": c.is_primary,
                "consent_status": c.consent_status,
                "verified_at": c.verified_at.isoformat() if c.verified_at else None
            })
        return results

    @staticmethod
    def link_user_by_invite(parent_id: int, invite_code: str) -> Dict[str, Any]:
        """Link a user to this parent using the invite code."""
        return ContactService.link_guardian(parent_id, invite_code)

    @staticmethod
    def get_parent_dashboard(parent_id: int, target_user_id: Optional[int] = None) -> Dict[str, Any]:
        """
        Aggregate real-time safety status across 12 required sections
        strictly for authorized linked users.
        """
        # 1. Resolve authorized link
        contacts_query = (
            TrustedContact.query.filter_by(parent_user_id=parent_id)
            .filter(TrustedContact.consent_status.in_(["ACCEPTED", "VERIFIED", "ACTIVE"]))
        )

        if target_user_id:
            contact = contacts_query.filter_by(user_id=target_user_id).first()
            if not contact:
                raise ForbiddenException("You are not authorized to monitor this user's journey.")
        else:
            # Default to primary or first linked contact
            contact = contacts_query.order_by(TrustedContact.is_primary.desc(), TrustedContact.id.asc()).first()
            if not contact:
                return {
                    "has_linked_user": False,
                    "message": "No linked family members found. Link using an invitation code.",
                    "linked_user": None,
                    "server_time": datetime.now(timezone.utc).isoformat()
                }

        user = contact.user
        if not user:
            raise NotFoundException("Linked user record not found.")

        # 1. Linked Family Member Section
        linked_member_data = {
            "user_id": user.id,
            "full_name": user.full_name,
            "phone_number": user.phone_number,
            "relationship": contact.relationship,
            "is_primary": contact.is_primary,
            "verified_at": contact.verified_at.isoformat() if contact.verified_at else None
        }

        # 2-4. Active Journey Status, Start Time, Expected Arrival
        active_journey = (
            Journey.query.filter(
                Journey.user_id == user.id,
                Journey.status.in_(["IN_PROGRESS", "ACTIVE", "STARTED", "DELAYED", "SOS_ACTIVE"])
            )
            .order_by(Journey.id.desc())
            .first()
        )

        journey_data = None
        latest_location_data = None
        last_update_time = None
        checkin_data = None
        delay_data = {"is_delayed": False, "delay_minutes": 0, "status_text": "On Schedule"}
        deviation_alerts = []
        unexpected_stops = []
        risk_data = None
        missed_checkins_count = 0

        if active_journey:
            journey_data = {
                "journey_id": active_journey.id,
                "title": active_journey.journey_title,
                "status": active_journey.status,
                "start_location": {
                    "name": active_journey.start_location_name,
                    "address": active_journey.start_location_address
                },
                "destination": {
                    "name": active_journey.destination_name,
                    "address": active_journey.destination_address
                },
                "planned_start_time": active_journey.planned_start_time.isoformat() if active_journey.planned_start_time else None,
                "actual_start_time": active_journey.actual_start_time.isoformat() if active_journey.actual_start_time else None,
                "expected_arrival_time": active_journey.expected_arrival_time.isoformat() if active_journey.expected_arrival_time else None,
                "is_active": True
            }

            # 5-6. Latest Shared Location & Update Time
            latest_loc = (
                JourneyLocation.query.filter_by(journey_id=active_journey.id)
                .order_by(JourneyLocation.recorded_at.desc(), JourneyLocation.id.desc())
                .first()
            )
            if latest_loc:
                latest_location_data = {
                    "latitude": latest_loc.latitude,
                    "longitude": latest_loc.longitude,
                    "speed": latest_loc.speed,
                    "speed_kmh": round(latest_loc.speed * 3.6, 1) if latest_loc.speed is not None else 0.0,
                    "accuracy": latest_loc.accuracy,
                    "bearing": latest_loc.bearing,
                    "altitude": latest_loc.altitude,
                    "recorded_at": latest_loc.recorded_at.isoformat() if latest_loc.recorded_at else None
                }
                last_update_time = latest_loc.recorded_at.isoformat() if latest_loc.recorded_at else None

            # 7. Check-In Status & Missed Check-Ins
            latest_checkin = (
                CheckIn.query.filter_by(journey_id=active_journey.id)
                .order_by(CheckIn.scheduled_at.desc())
                .first()
            )
            missed_checkins = (
                CheckIn.query.filter_by(journey_id=active_journey.id, status="MISSED")
                .order_by(CheckIn.deadline_at.desc())
                .all()
            )
            missed_checkins_count = len(missed_checkins)
            missed_list = [
                {
                    "checkin_id": mc.id,
                    "scheduled_at": mc.scheduled_at.isoformat() if mc.scheduled_at else None,
                    "deadline_at": mc.deadline_at.isoformat() if mc.deadline_at else None
                }
                for mc in missed_checkins[:5]
            ]

            if latest_checkin:
                status_text_map = {
                    "CONFIRMED_SAFE": "Traveler confirmed safe on latest check-in",
                    "MISSED": "Latest safety check-in was missed past deadline",
                    "SCHEDULED": "Next safety check-in is scheduled",
                    "REMINDED": "Safety check-in reminder sent; awaiting confirmation",
                    "CANCELLED": "Check-in cancelled"
                }
                checkin_data = {
                    "checkin_id": latest_checkin.id,
                    "status": latest_checkin.status,
                    "scheduled_at": latest_checkin.scheduled_at.isoformat() if latest_checkin.scheduled_at else None,
                    "scheduled_time": latest_checkin.scheduled_at.isoformat() if latest_checkin.scheduled_at else None,
                    "deadline_at": latest_checkin.deadline_at.isoformat() if latest_checkin.deadline_at else None,
                    "responded_at": latest_checkin.responded_at.isoformat() if latest_checkin.responded_at else None,
                    "response_type": latest_checkin.response_type,
                    "checkin_type": latest_checkin.response_type,
                    "missed_count": missed_checkins_count,
                    "missed_checkins": missed_list,
                    "status_text": status_text_map.get(latest_checkin.status, "Check-in monitoring active")
                }
            else:
                checkin_data = {
                    "status": "SCHEDULED",
                    "missed_count": missed_checkins_count,
                    "missed_checkins": missed_list,
                    "status_text": "Check-ins active and monitoring"
                }

            # 8. Journey Delay Status
            delay_summary = JourneyDelayService.get_delay_summary(active_journey.id, user.id)
            if delay_summary.get("is_delayed"):
                mins = delay_summary.get("minutes_delayed", 0)
                delay_data = {
                    "is_delayed": True,
                    "delayed_at": delay_summary.get("delayed_at"),
                    "delay_minutes": mins,
                    "status_text": f"Journey delayed by {mins} min(s) beyond estimated arrival"
                }

            # 9. Route Deviation Alerts
            deviations = (
                SafetyEvent.query.filter_by(
                    journey_id=active_journey.id,
                    event_type="ROUTE_DEVIATION"
                )
                .order_by(SafetyEvent.detected_at.desc())
                .all()
            )
            deviation_alerts = [
                {
                    "id": d.id,
                    "severity": d.severity,
                    "status": d.status,
                    "trigger_reason": d.trigger_reason,
                    "deviation_distance": d.deviation_distance,
                    "detected_at": d.detected_at.isoformat() if d.detected_at else None
                }
                for d in deviations
            ]

            # 10. Unexpected Stop Alerts
            stops = (
                SafetyEvent.query.filter_by(
                    journey_id=active_journey.id,
                    event_type="UNEXPECTED_STOP"
                )
                .order_by(SafetyEvent.detected_at.desc())
                .all()
            )
            unexpected_stops = [
                {
                    "id": s.id,
                    "severity": s.severity,
                    "status": s.status,
                    "trigger_reason": s.trigger_reason,
                    "duration_seconds": s.duration_seconds,
                    "detected_at": s.detected_at.isoformat() if s.detected_at else None
                }
                for s in stops
            ]

            # 10b. ML Risk Analysis Summary
            latest_risk = (
                RiskAnalysis.query.filter_by(journey_id=active_journey.id)
                .order_by(RiskAnalysis.analyzed_at.desc(), RiskAnalysis.id.desc())
                .first()
            )
            if latest_risk:
                risk_dict = latest_risk.to_dict()
                risk_data = {
                    "id": latest_risk.id,
                    "risk_score": risk_dict["risk_score"],
                    "risk_category": latest_risk.risk_category,
                    "contributing_factors": risk_dict["contributing_factors"],
                    "model_version": latest_risk.model_version,
                    "analyzed_at": risk_dict["analyzed_at"]
                }

        # 11. Emergency / SOS Alert Status (user-wide active alert)
        active_emergency = (
            EmergencyEvent.query.filter(
                EmergencyEvent.user_id == user.id,
                EmergencyEvent.status.in_(["ACTIVE", "TRIGGERED", "ESCALATED"])
            )
            .order_by(EmergencyEvent.trigger_timestamp.desc())
            .first()
        )

        emergency_data = {
            "is_emergency_active": False,
            "status": "NORMAL",
            "status_text": "All safety parameters normal"
        }
        if active_emergency:
            emergency_data = {
                "is_emergency_active": True,
                "event_id": active_emergency.id,
                "trigger_type": active_emergency.trigger_type,
                "status": active_emergency.status,
                "current_escalation_level": active_emergency.current_escalation_level,
                "max_escalation_level": active_emergency.max_escalation_level,
                "trigger_timestamp": active_emergency.trigger_timestamp.isoformat() if active_emergency.trigger_timestamp else None,
                "latitude": active_emergency.latitude,
                "longitude": active_emergency.longitude,
                "location_address": active_emergency.location_address,
                "status_text": f"CRITICAL: Emergency Alert active (Level {active_emergency.current_escalation_level})"
            }

        # 11b. Emergency Event History (Sanitized for linked parent)
        past_emergencies = (
            EmergencyEvent.query.filter_by(user_id=user.id)
            .order_by(EmergencyEvent.trigger_timestamp.desc())
            .limit(10)
            .all()
        )
        emergency_history_data = [
            {
                "event_id": ev.id,
                "journey_id": ev.journey_id,
                "trigger_type": ev.trigger_type,
                "status": ev.status,
                "current_escalation_level": ev.current_escalation_level,
                "trigger_timestamp": ev.trigger_timestamp.isoformat() if ev.trigger_timestamp else None,
                "cancellation_timestamp": ev.cancellation_timestamp.isoformat() if ev.cancellation_timestamp else None,
                "cancellation_reason": ev.cancellation_reason,
                "latitude": ev.latitude,
                "longitude": ev.longitude,
                "location_address": ev.location_address
            }
            for ev in past_emergencies
        ]

        # 12. Journey History (Subject to authorized sharing permissions)
        past_journeys = (
            Journey.query.filter(
                Journey.user_id == user.id,
                Journey.status.in_(["COMPLETED", "CANCELLED"])
            )
            .order_by(Journey.created_at.desc())
            .limit(10)
            .all()
        )
        history_data = [
            {
                "journey_id": pj.id,
                "title": pj.journey_title,
                "destination": pj.destination_name,
                "status": pj.status,
                "start_time": pj.actual_start_time.isoformat() if pj.actual_start_time else pj.planned_start_time.isoformat(),
                "arrival_time": pj.actual_arrival_time.isoformat() if pj.actual_arrival_time else None,
                "is_delayed": pj.is_delayed
            }
            for pj in past_journeys
        ]

        # Overall Status Calculation
        overall_status = "SAFE"
        if emergency_data["is_emergency_active"]:
            overall_status = "EMERGENCY"
        elif active_journey and (
            deviation_alerts
            or unexpected_stops
            or delay_data.get("is_delayed")
            or missed_checkins_count > 0
            or (risk_data and risk_data.get("risk_category") in ("HIGH", "CRITICAL"))
        ):
            overall_status = "WARNING"
        elif active_journey:
            overall_status = "MONITORING"

        now_utc = datetime.now(timezone.utc).isoformat()

        return {
            "has_linked_user": True,
            "overall_status": overall_status,
            "server_time": now_utc,
            "last_synced_at": now_utc,
            "sections": {
                "linked_family_member": linked_member_data,
                "journey_status": {
                    "has_active_journey": active_journey is not None,
                    "journey": journey_data
                },
                "latest_location": latest_location_data,
                "last_location_update_time": last_update_time,
                "checkin_status": checkin_data,
                "delay_status": delay_data,
                "route_deviation_alerts": deviation_alerts,
                "unexpected_stop_alerts": unexpected_stops,
                "risk_analysis": risk_data,
                "emergency_sos_status": emergency_data,
                "emergency_history": emergency_history_data,
                "journey_history": history_data
            }
        }

    @staticmethod
    def get_parent_history(parent_id: int, target_user_id: int, page: int = 1, per_page: int = 10) -> Dict[str, Any]:
        """Fetch paginated journey history for an authorized linked user."""
        contact = (
            TrustedContact.query.filter_by(parent_user_id=parent_id, user_id=target_user_id)
            .filter(TrustedContact.consent_status.in_(["ACCEPTED", "VERIFIED", "ACTIVE"]))
            .first()
        )
        if not contact:
            raise ForbiddenException("You are not authorized to view journey history for this user.")

        pagination = (
            Journey.query.filter(
                Journey.user_id == target_user_id,
                Journey.status.in_(["COMPLETED", "CANCELLED"])
            )
            .order_by(Journey.created_at.desc())
            .paginate(page=page, per_page=per_page, error_out=False)
        )

        items = [
            {
                "journey_id": j.id,
                "title": j.journey_title,
                "start_location": j.start_location_name,
                "destination": j.destination_name,
                "status": j.status,
                "planned_start_time": j.planned_start_time.isoformat() if j.planned_start_time else None,
                "actual_start_time": j.actual_start_time.isoformat() if j.actual_start_time else None,
                "actual_arrival_time": j.actual_arrival_time.isoformat() if j.actual_arrival_time else None,
                "is_delayed": j.is_delayed
            }
            for j in pagination.items
        ]

        return {
            "items": items,
            "total": pagination.total,
            "page": pagination.page,
            "per_page": pagination.per_page,
            "pages": pagination.pages
        }
