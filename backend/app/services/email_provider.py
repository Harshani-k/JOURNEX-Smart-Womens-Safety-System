"""
JOURNEX – Zero-Cost Gmail OTP Providers (Gmail OAuth2 REST API & Gmail SMTP)
Supports:
1. GmailOAuthApiProvider: Uses GMAIL_CLIENT_ID, GMAIL_CLIENT_SECRET, GMAIL_REFRESH_TOKEN, GMAIL_SENDER_EMAIL
   via https://oauth2.googleapis.com/token and Gmail REST API v1 (no extra pip dependencies).
2. GmailSmtpProvider: Uses GMAIL_SENDER_EMAIL and GMAIL_APP_PASSWORD via smtp.gmail.com:587.
"""

import base64
import json
import logging
import os
import smtplib
import urllib.error
import urllib.parse
import urllib.request
from email.message import EmailMessage
from typing import Optional

logger = logging.getLogger(__name__)


def _build_otp_email(sender_email: str, recipient_email: str, otp_code: str, full_name: str) -> EmailMessage:
    msg = EmailMessage()
    msg["Subject"] = "JOURNEX Password Reset OTP"
    msg["From"] = sender_email
    msg["To"] = recipient_email
    msg.set_content(
        f"Hello {full_name},\n\n"
        f"Your JOURNEX password reset verification code is: {otp_code}\n\n"
        f"This code is valid for 5 minutes. Do not share it with anyone.\n\n"
        f"— JOURNEX Safety System"
    )
    return msg


class GmailOAuthApiProvider:
    """Sends password-reset OTP emails using Google OAuth2 refresh token + Gmail REST API."""

    TOKEN_URL = "https://oauth2.googleapis.com/token"
    SEND_URL = "https://gmail.googleapis.com/gmail/v1/users/me/messages/send"

    def __init__(
        self,
        client_id: Optional[str] = None,
        client_secret: Optional[str] = None,
        refresh_token: Optional[str] = None,
        sender_email: Optional[str] = None,
    ):
        self.client_id = (client_id or os.getenv("GMAIL_CLIENT_ID", "")).strip()
        self.client_secret = (client_secret or os.getenv("GMAIL_CLIENT_SECRET", "")).strip()
        self.refresh_token = (refresh_token or os.getenv("GMAIL_REFRESH_TOKEN", "")).strip()
        self.sender_email = (sender_email or os.getenv("GMAIL_SENDER_EMAIL", "me")).strip()

    def is_configured(self) -> bool:
        return bool(self.client_id and self.client_secret and self.refresh_token)

    def _fetch_access_token(self) -> str:
        form = urllib.parse.urlencode({
            "client_id": self.client_id,
            "client_secret": self.client_secret,
            "refresh_token": self.refresh_token,
            "grant_type": "refresh_token",
        }).encode("utf-8")
        req = urllib.request.Request(
            self.TOKEN_URL,
            data=form,
            headers={"Content-Type": "application/x-www-form-urlencoded"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=10) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
            return payload["access_token"]

    def send_otp_email(self, recipient_email: str, otp_code: str, full_name: str = "Traveler") -> dict:
        if not self.is_configured():
            return {"success": False, "error": "Gmail OAuth2 credentials are not configured."}

        try:
            access_token = self._fetch_access_token()
            msg = _build_otp_email(self.sender_email, recipient_email, otp_code, full_name)
            raw_b64 = base64.urlsafe_b64encode(msg.as_bytes()).decode("utf-8")
            body = json.dumps({"raw": raw_b64}).encode("utf-8")

            req = urllib.request.Request(
                self.SEND_URL,
                data=body,
                headers={
                    "Authorization": f"Bearer {access_token}",
                    "Content-Type": "application/json",
                },
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=10) as resp:
                result = json.loads(resp.read().decode("utf-8"))
            logger.info("Password reset OTP email sent via Gmail OAuth2 API (id=%s).", result.get("id"))
            return {"success": True, "provider_message_id": result.get("id", "gmail_api")}
        except Exception as exc:
            logger.error("Gmail OAuth2 API OTP delivery failed: %s", exc)
            return {"success": False, "error": str(exc)}


class GmailSmtpProvider:
    """Sends password-reset OTP emails using a configured Gmail address and App Password."""

    SMTP_HOST = "smtp.gmail.com"
    SMTP_PORT = 587

    def __init__(
        self,
        sender_email: Optional[str] = None,
        app_password: Optional[str] = None,
    ):
        self.sender_email = (sender_email or os.getenv("GMAIL_SENDER_EMAIL", "")).strip()
        self.app_password = (app_password or os.getenv("GMAIL_APP_PASSWORD", "")).strip()

    def is_configured(self) -> bool:
        return bool(
            self.sender_email
            and self.app_password
            and not self.sender_email.startswith("replace_with_")
            and not self.app_password.startswith("replace_with_")
        )

    def send_otp_email(self, recipient_email: str, otp_code: str, full_name: str = "Traveler") -> dict:
        if not self.is_configured():
            return {"success": False, "error": "Gmail SMTP credentials are not configured."}

        msg = _build_otp_email(self.sender_email, recipient_email, otp_code, full_name)
        try:
            with smtplib.SMTP(self.SMTP_HOST, self.SMTP_PORT, timeout=10) as server:
                server.starttls()
                server.login(self.sender_email, self.app_password)
                server.send_message(msg)
            logger.info("Password reset OTP email sent via Gmail SMTP.")
            return {"success": True, "provider_message_id": "gmail_smtp"}
        except Exception as exc:
            logger.error("Gmail SMTP OTP delivery failed: %s", exc)
            return {"success": False, "error": str(exc)}


def get_gmail_otp_provider():
    oauth_provider = GmailOAuthApiProvider()
    if oauth_provider.is_configured():
        return oauth_provider
    smtp_provider = GmailSmtpProvider()
    if smtp_provider.is_configured():
        return smtp_provider
    return None
