"""
JOURNEX – SMS Alert Provider Abstraction & MSG91 Gateway Integration
Phase 12: Real SMS Gateway Integration

Supports:
1. MockAlertProvider: Zero-cellular simulation for unit tests & local development.
2. MSG91AlertProvider: Official MSG91 Flow API v5 integration for production DLT SMS dispatch.
"""

import abc
import os
import json
import logging
import uuid
import urllib.request
import urllib.error
from typing import Dict, Any, Optional

logger = logging.getLogger(__name__)

class AlertProviderInterface(abc.ABC):
    """Abstract provider interface for emergency notification dispatch."""

    provider_name: str = "UNKNOWN"
    is_mock: bool = False

    @abc.abstractmethod
    def send_sms(
        self,
        phone_number: str,
        message: str,
        template_variables: Optional[Dict[str, str]] = None
    ) -> Dict[str, Any]:
        """
        Send an emergency SMS alert to a recipient.
        Returns dictionary containing:
        - success (bool)
        - provider_message_id (str)
        - status ("DELIVERY_CONFIRMED", "DELIVERY_ATTEMPTED", "DELIVERY_FAILED", "DELIVERED", "SENT", "FAILED")
        - error (str or None)
        - is_mock (bool)
        """
        pass

class MockAlertProvider(AlertProviderInterface):
    """
    Mock SMS provider for local testing and development.
    Explicitly tags all dispatches as simulated mock alerts. Zero real SMS sent.
    Never reports cellular SMS delivery.
    """

    provider_name = "MOCK"
    is_mock = True

    def __init__(self, simulate_failure: bool = False):
        self.simulate_failure = simulate_failure
        self.dispatched_messages = []

    def send_sms(
        self,
        phone_number: str,
        message: str,
        template_variables: Optional[Dict[str, str]] = None
    ) -> Dict[str, Any]:
        msg_id = f"mock_sms_{uuid.uuid4().hex[:12]}"
        masked_phone = f"{phone_number[:3]}***{phone_number[-4:]}" if len(phone_number) >= 7 else phone_number

        if self.simulate_failure:
            logger.warning("[MOCK_SMS_PROVIDER] Simulated dispatch FAILURE to %s (ID: %s)", masked_phone, msg_id)
            return {
                "success": False,
                "provider_message_id": msg_id,
                "status": "FAILED",
                "error": "Simulated carrier gateway timeout.",
                "is_mock": True,
                "real_sms_sent": False
            }

        logger.info("[MOCK_SMS_PROVIDER] Logged alert for %s (ID: %s) [MOCK active: zero cellular SMS sent]", masked_phone, msg_id)
        record = {
            "msg_id": msg_id,
            "recipient": phone_number,
            "message": message,
            "template_variables": template_variables or {},
            "status": "MOCK_LOGGED",
            "is_mock": True,
            "real_sms_sent": False
        }
        self.dispatched_messages.append(record)

        return {
            "success": True,
            "provider_message_id": msg_id,
            "status": "MOCK_LOGGED",
            "error": None,
            "is_mock": True,
            "real_sms_sent": False
        }

class MSG91AlertProvider(AlertProviderInterface):
    """
    Production MSG91 SMS Gateway Integration using the official Flow API v5.
    Supports Indian TRAI DLT registered templates, sender IDs, and delivery tracking.
    """

    provider_name = "MSG91"
    is_mock = False
    DEFAULT_BASE_URL = "https://control.msg91.com/api/v5/flow/"
    DEFAULT_TIMEOUT_SECONDS = 5

    def __init__(
        self,
        auth_key: Optional[str] = None,
        template_id: Optional[str] = None,
        sender_id: Optional[str] = None,
        api_base_url: Optional[str] = None,
        timeout_seconds: int = DEFAULT_TIMEOUT_SECONDS
    ):
        self.auth_key = auth_key or os.getenv("MSG91_AUTH_KEY", "").strip()
        self.template_id = template_id or os.getenv("MSG91_TEMPLATE_ID", "").strip()
        self.sender_id = sender_id or os.getenv("MSG91_SENDER_ID", "JRNEXS").strip()
        self.api_base_url = api_base_url or os.getenv("MSG91_API_BASE_URL", self.DEFAULT_BASE_URL).strip()
        self.timeout_seconds = timeout_seconds

    def is_configured(self) -> bool:
        """Check if mandatory MSG91 credentials and template IDs are configured."""
        if not self.auth_key or not self.template_id:
            return False
        if self.auth_key.startswith("replace_with_") or self.template_id.startswith("replace_with_"):
            return False
        return True

    def send_sms(
        self,
        phone_number: str,
        message: str,
        template_variables: Optional[Dict[str, str]] = None
    ) -> Dict[str, Any]:
        """
        Dispatches emergency SMS alert via MSG91 Flow API.
        Fails safely if configuration is missing without throwing unhandled exceptions.
        """
        masked_phone = f"{phone_number[:3]}***{phone_number[-4:]}" if len(phone_number) >= 7 else phone_number

        if not self.is_configured():
            logger.error("[MSG91AlertProvider] Dispatch aborted: MSG91 credentials or template ID missing from environment.")
            return {
                "success": False,
                "provider_message_id": None,
                "status": "FAILED",
                "error": "MSG91 gateway credentials not configured.",
                "is_mock": False
            }

        # Normalize phone number to standard mobile format (stripping '+' for MSG91 format)
        cleaned_phone = phone_number.strip().replace(" ", "").replace("-", "")
        if cleaned_phone.startswith("+"):
            cleaned_phone = cleaned_phone[1:]
        # Prepend 91 if 10-digit Indian mobile
        if len(cleaned_phone) == 10 and cleaned_phone.isdigit():
            cleaned_phone = f"91{cleaned_phone}"

        variables = template_variables or {}
        # Ensure default fallback values for template variables
        variables.setdefault("message", message)

        payload = {
            "template_id": self.template_id,
            "short_url": 0,
            "recipients": [
                {
                    "mobiles": cleaned_phone,
                    **variables
                }
            ]
        }

        headers = {
            "authkey": self.auth_key,
            "content-type": "application/json",
            "accept": "application/json"
        }

        req_data = json.dumps(payload).encode("utf-8")
        req = urllib.request.Request(self.api_base_url, data=req_data, headers=headers, method="POST")

        try:
            with urllib.request.urlopen(req, timeout=self.timeout_seconds) as resp:
                body = resp.read().decode("utf-8")
                resp_json = json.loads(body) if body else {}

                # MSG91 returns "type": "success" or "status": "success" with request_id or message_id
                request_id = resp_json.get("request_id") or resp_json.get("message")
                is_success = resp.status in (200, 201, 202) and resp_json.get("type") != "error"

                if is_success:
                    logger.info("[MSG91AlertProvider] SMS accepted by gateway for %s (Request ID: %s)", masked_phone, request_id)
                    return {
                        "success": True,
                        "provider_message_id": str(request_id) if request_id else f"msg91_{uuid.uuid4().hex[:10]}",
                        "status": "SENT",
                        "error": None,
                        "is_mock": False
                    }
                else:
                    err_msg = resp_json.get("message") or "Gateway rejected payload."
                    logger.warning("[MSG91AlertProvider] Gateway error for %s: %s", masked_phone, err_msg)
                    return {
                        "success": False,
                        "provider_message_id": None,
                        "status": "FAILED",
                        "error": err_msg,
                        "is_mock": False
                    }

        except urllib.error.HTTPError as e:
            body = e.read().decode("utf-8")
            logger.error("[MSG91AlertProvider] HTTP Error %d dispatching to %s: %s", e.code, masked_phone, body)
            return {
                "success": False,
                "provider_message_id": None,
                "status": "FAILED",
                "error": f"Gateway HTTP Error: {e.code}",
                "is_mock": False
            }
        except urllib.error.URLError as e:
            logger.error("[MSG91AlertProvider] Network timeout/unreachable dispatching to %s: %s", masked_phone, e.reason)
            return {
                "success": False,
                "provider_message_id": None,
                "status": "FAILED",
                "error": "Gateway connection timeout.",
                "is_mock": False
            }
        except Exception as e:
            logger.error("[MSG91AlertProvider] Unexpected exception dispatching to %s: %s", masked_phone, e)
            return {
                "success": False,
                "provider_message_id": None,
                "status": "FAILED",
                "error": "Unexpected provider error.",
                "is_mock": False
            }

# Default mock instance for test suites
_default_mock_provider: AlertProviderInterface = MockAlertProvider()
_active_provider_override: Optional[AlertProviderInterface] = None

def get_alert_provider() -> AlertProviderInterface:
    """
    Return active alert provider instance.
    Checks manual override first (useful in tests), then ALERT_PROVIDER_TYPE env var.
    Defaults safely to MockAlertProvider.
    """
    global _active_provider_override
    if _active_provider_override is not None:
        return _active_provider_override

    provider_type = os.getenv("ALERT_PROVIDER_TYPE", "MOCK").strip().upper()
    if provider_type == "MSG91":
        return MSG91AlertProvider()

    return _default_mock_provider


def get_otp_sms_provider() -> Optional[AlertProviderInterface]:
    """
    Return a real configured SMS provider for security-critical OTP delivery.
    Never falls back to MockAlertProvider; returns None if MSG91 credentials
    or DLT configuration are unavailable or MOCK provider is active.
    """
    global _active_provider_override
    if _active_provider_override is not None:
        if getattr(_active_provider_override, "is_mock", False):
            return None
        return _active_provider_override

    provider_type = os.getenv("ALERT_PROVIDER_TYPE", "MOCK").strip().upper()
    if provider_type != "MSG91":
        return None

    otp_template_id = os.getenv("MSG91_OTP_TEMPLATE_ID", "").strip() or os.getenv("MSG91_TEMPLATE_ID", "").strip()
    provider = MSG91AlertProvider(template_id=otp_template_id)
    if not provider.is_configured():
        return None
    return provider

def set_alert_provider(provider: Optional[AlertProviderInterface]):
    """Override active provider instance (essential for unit testing failure modes and mocks)."""
    global _active_provider_override
    _active_provider_override = provider
