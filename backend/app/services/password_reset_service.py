import hmac
import hashlib
import logging
import secrets
from datetime import datetime, timedelta, timezone
from typing import Optional

from flask import current_app

from app.extensions import db
from app.models.password_reset_otp import PasswordResetOTP
from app.models.user import User
from app.services.alert_provider import get_otp_sms_provider
from app.services.email_provider import get_gmail_otp_provider
from app.utils.exceptions import (
    BadRequestException,
    ForbiddenException,
    NotFoundException,
    ServiceUnavailableException,
    TooManyRequestsException,
    UnauthorizedException,
)

logger = logging.getLogger(__name__)

OTP_EXPIRY_MINUTES = 5
RESEND_COOLDOWN_SECONDS = 60
OTP_MAX_ATTEMPTS = 5
RESET_TOKEN_EXPIRY_MINUTES = 10


def _ensure_utc(dt: Optional[datetime]) -> Optional[datetime]:
    """Normalize SQLite naive datetimes to timezone-aware UTC datetimes."""
    if dt is None:
        return None
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def _hash_secret(purpose: str, phone_number: str, raw_value: str) -> str:
    """Compute keyed HMAC-SHA256 digest without storing plaintext OTP/reset tokens."""
    secret_key = str(current_app.config.get("SECRET_KEY", "journex-otp-key")).encode("utf-8")
    message = f"{purpose}:{phone_number}:{raw_value}".encode("utf-8")
    return hmac.new(secret_key, message, hashlib.sha256).hexdigest()


def _find_user_for_reset(phone_number: str, expected_role: Optional[str] = None) -> User:
    user = User.query.filter_by(phone_number=phone_number).first()
    if not user:
        raise NotFoundException("No registered account found for this mobile number.")
    if not user.is_active:
        raise ForbiddenException("This account is inactive and cannot reset its password.")
    if expected_role and user.role != expected_role:
        raise ForbiddenException(
            f"This mobile number is not registered for the selected {expected_role.lower()} login."
        )
    return user


class PasswordResetService:
    """Production-ready OTP generation, MSG91 delivery, verification, and password reset service."""

    @staticmethod
    def issue_sim_verified_reset_token(phone_number: str, role: Optional[str] = None) -> dict:
        """
        Issue a short-lived password reset token directly when on-device SIM verification
        confirms the registered phone number's SIM card is present on the mobile device.
        """
        user = _find_user_for_reset(phone_number, expected_role=role)
        now = datetime.now(timezone.utc)

        (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(PasswordResetOTP.invalidated_at.is_(None), PasswordResetOTP.used_at.is_(None))
            .update({"invalidated_at": now}, synchronize_session=False)
        )

        reset_token = secrets.token_urlsafe(32)
        record = PasswordResetOTP(
            user_id=user.id,
            phone_number=user.phone_number,
            otp_hash=_hash_secret("otp", user.phone_number, "SIM_VERIFIED"),
            attempts=0,
            max_attempts=OTP_MAX_ATTEMPTS,
            expires_at=now + timedelta(minutes=RESET_TOKEN_EXPIRY_MINUTES),
            last_sent_at=now,
            verified_at=now,
            reset_token_hash=_hash_secret("reset", user.phone_number, reset_token),
            reset_token_expires_at=now + timedelta(minutes=RESET_TOKEN_EXPIRY_MINUTES),
        )
        db.session.add(record)
        db.session.commit()

        logger.info("Direct SIM-verified reset token issued for user_id=%d", user.id)
        return {
            "verified": True,
            "phone_number": user.phone_number,
            "reset_token": reset_token,
            "expires_in_seconds": RESET_TOKEN_EXPIRY_MINUTES * 60,
        }

    @staticmethod
    def request_otp(phone_number: str, role: Optional[str] = None) -> dict:
        gmail_provider = get_gmail_otp_provider()
        sms_provider = get_otp_sms_provider()
        if gmail_provider is None and sms_provider is None:
            logger.warning("Password reset OTP aborted: neither Gmail SMTP nor MSG91 SMS gateway is configured.")
            raise ServiceUnavailableException(
                "OTP delivery is not configured on the server. Configure Gmail SMTP (GMAIL_SENDER_EMAIL, GMAIL_APP_PASSWORD) or MSG91 credentials."
            )

        # Anti-enumeration: never disclose whether a phone number is registered,
        # inactive, or associated with a different role.
        user = User.query.filter_by(phone_number=phone_number).first()
        if not user or not user.is_active or (role and user.role != role):
            masked_phone = f"{phone_number[:3]}***{phone_number[-4:]}" if len(phone_number) >= 7 else "***"
            logger.info("Password reset OTP request ignored silently for %s (anti-enumeration).", masked_phone)
            return {
                "phone_number": phone_number,
                "expires_in_seconds": OTP_EXPIRY_MINUTES * 60,
                "resend_cooldown_seconds": RESEND_COOLDOWN_SECONDS,
                "provider_message_id": None,
            }

        now = datetime.now(timezone.utc)

        # Enforce resend cooldown against the most recent active/sent OTP
        latest_record = (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(PasswordResetOTP.used_at.is_(None))
            .order_by(PasswordResetOTP.id.desc())
            .first()
        )
        if latest_record and latest_record.invalidated_at is None:
            last_sent = _ensure_utc(latest_record.last_sent_at)
            if last_sent is not None:
                elapsed = (now - last_sent).total_seconds()
                if elapsed < RESEND_COOLDOWN_SECONDS:
                    retry_after = max(1, int(RESEND_COOLDOWN_SECONDS - elapsed))
                    raise TooManyRequestsException(
                        f"Please wait {retry_after} seconds before requesting another OTP.",
                        payload={"retry_after_seconds": retry_after},
                    )

        otp_code = f"{secrets.randbelow(1_000_000):06d}"

        if gmail_provider is not None and user.email:
            dispatch_result = gmail_provider.send_otp_email(
                recipient_email=user.email,
                otp_code=otp_code,
                full_name=user.full_name or "Traveler",
            )
            if not dispatch_result.get("success"):
                logger.error("Password reset OTP Gmail delivery failed for user_id=%d: %s", user.id, dispatch_result.get("error"))
                raise ServiceUnavailableException(
                    "Unable to deliver OTP via Gmail at this moment. Please try again later."
                )
        elif sms_provider is not None:
            dispatch_result = sms_provider.send_sms(
                phone_number=user.phone_number,
                message="JOURNEX password reset verification code. Valid for 5 minutes.",
                template_variables={
                    "otp": otp_code,
                    "var1": otp_code,
                    "var": otp_code,
                },
            )
            if not dispatch_result.get("success") or dispatch_result.get("is_mock"):
                err_detail = dispatch_result.get("error") or "SMS provider rejected the request."
                masked_phone = f"{user.phone_number[:3]}***{user.phone_number[-4:]}"
                logger.error("Password reset OTP SMS delivery failed for %s: %s", masked_phone, err_detail)
                raise ServiceUnavailableException(
                    "Unable to deliver OTP via SMS at this moment. Please try again later."
                )
        else:
            raise ServiceUnavailableException("No OTP delivery channel available for this user.")

        # Invalidate any earlier un-used OTP requests for this user before persisting the new OTP
        (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(PasswordResetOTP.invalidated_at.is_(None), PasswordResetOTP.used_at.is_(None))
            .update({"invalidated_at": now}, synchronize_session=False)
        )

        otp_record = PasswordResetOTP(
            user_id=user.id,
            phone_number=user.phone_number,
            otp_hash=_hash_secret("otp", user.phone_number, otp_code),
            attempts=0,
            max_attempts=OTP_MAX_ATTEMPTS,
            expires_at=now + timedelta(minutes=OTP_EXPIRY_MINUTES),
            last_sent_at=now,
        )
        db.session.add(otp_record)
        db.session.commit()

        masked_phone = f"{user.phone_number[:3]}***{user.phone_number[-4:]}"
        logger.info("Password reset OTP dispatched for user_id=%d (%s)", user.id, masked_phone)

        return {
            "phone_number": user.phone_number,
            "expires_in_seconds": OTP_EXPIRY_MINUTES * 60,
            "resend_cooldown_seconds": RESEND_COOLDOWN_SECONDS,
            "provider_message_id": dispatch_result.get("provider_message_id"),
        }

    @staticmethod
    def verify_otp(phone_number: str, otp: str, role: Optional[str] = None) -> dict:
        user = _find_user_for_reset(phone_number, expected_role=role)
        now = datetime.now(timezone.utc)

        record = (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(
                PasswordResetOTP.verified_at.is_(None),
                PasswordResetOTP.used_at.is_(None),
                PasswordResetOTP.invalidated_at.is_(None),
            )
            .order_by(PasswordResetOTP.id.desc())
            .first()
        )
        if not record:
            raise BadRequestException("No active OTP request found. Please request a new OTP.")

        if record.attempts >= record.max_attempts:
            record.invalidated_at = now
            db.session.commit()
            raise TooManyRequestsException(
                "Maximum OTP verification attempts exceeded. Please request a new OTP."
            )

        expires_at = _ensure_utc(record.expires_at)
        if expires_at is None or now > expires_at:
            record.invalidated_at = now
            db.session.commit()
            raise BadRequestException("OTP has expired. Please request a new OTP.")

        candidate_hash = _hash_secret("otp", user.phone_number, otp)
        if not hmac.compare_digest(record.otp_hash, candidate_hash):
            record.attempts += 1
            remaining = max(0, record.max_attempts - record.attempts)
            if remaining == 0:
                record.invalidated_at = now
                db.session.commit()
                raise TooManyRequestsException(
                    "Maximum OTP verification attempts exceeded. Please request a new OTP."
                )
            db.session.commit()
            raise BadRequestException(f"Invalid OTP. {remaining} attempt(s) remaining.")

        reset_token = secrets.token_urlsafe(32)
        record.verified_at = now
        record.reset_token_hash = _hash_secret("reset", user.phone_number, reset_token)
        record.reset_token_expires_at = now + timedelta(minutes=RESET_TOKEN_EXPIRY_MINUTES)
        db.session.commit()

        logger.info("Password reset OTP verified for user_id=%d", user.id)
        return {
            "verified": True,
            "phone_number": user.phone_number,
            "reset_token": reset_token,
            "expires_in_seconds": RESET_TOKEN_EXPIRY_MINUTES * 60,
        }

    @staticmethod
    def reset_password(
        phone_number: str,
        reset_token: str,
        new_password: str,
        role: Optional[str] = None,
    ) -> dict:
        user = _find_user_for_reset(phone_number, expected_role=role)
        now = datetime.now(timezone.utc)

        record = (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(
                PasswordResetOTP.verified_at.isnot(None),
                PasswordResetOTP.used_at.is_(None),
                PasswordResetOTP.invalidated_at.is_(None),
                PasswordResetOTP.reset_token_hash.isnot(None),
            )
            .order_by(PasswordResetOTP.id.desc())
            .first()
        )
        if not record:
            raise UnauthorizedException(
                "Password reset session is invalid or has already been used. Please verify OTP again."
            )

        token_expires_at = _ensure_utc(record.reset_token_expires_at)
        if token_expires_at is None or now > token_expires_at:
            record.invalidated_at = now
            db.session.commit()
            raise BadRequestException("Password reset session expired. Please request a new OTP.")

        expected_hash = _hash_secret("reset", user.phone_number, reset_token)
        if not hmac.compare_digest(record.reset_token_hash, expected_hash):
            raise UnauthorizedException("Invalid password reset verification token.")

        # Update password using Werkzeug scrypt hashing consistent with User.set_password
        user.set_password(new_password)
        # Revoke all existing access and refresh tokens by bumping token_version & timestamp
        user.token_version = (user.token_version or 0) + 1
        user.password_changed_at = now

        # Invalidate this OTP record and any other pending OTP records for this user
        record.used_at = now
        record.invalidated_at = now
        record.reset_token_hash = None
        (
            PasswordResetOTP.query.filter_by(user_id=user.id)
            .filter(PasswordResetOTP.invalidated_at.is_(None))
            .update({"invalidated_at": now}, synchronize_session=False)
        )
        db.session.commit()

        logger.info("Password updated and existing sessions revoked for user_id=%d", user.id)
        return {
            "password_updated": True,
            "phone_number": user.phone_number,
        }
