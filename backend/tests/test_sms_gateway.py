"""
JOURNEX – Phase 12 Test Suite: Real SMS Gateway & MSG91 Provider Integration
Covers:
- Mock provider successful dispatch
- Provider configuration missing (safe failure)
- Invalid phone number handling
- Multiple trusted contacts dispatch
- One contact succeeds and another fails (isolated failure)
- Provider timeout handling
- Provider gateway rejection handling
- Controlled retry behavior and limits
- Duplicate dispatch prevention (idempotency)
- Webhook signature/token validation
- Duplicate webhook handling (idempotency)
- Correct delivery status transitions
- Zero API key leakage in responses, dispatches, or errors
"""

import pytest
import os
from unittest.mock import patch, MagicMock
from app.extensions import db
from app.models.user import User
from app.models.trusted_contact import TrustedContact
from app.models.emergency_event import EmergencyEvent
from app.models.emergency_alert_dispatch import EmergencyAlertDispatch
from app.services.alert_provider import (
    MockAlertProvider,
    MSG91AlertProvider,
    get_alert_provider,
    set_alert_provider
)
from app.services.emergency_service import EmergencyService

@pytest.fixture
def auth_traveler(client):
    """Register and log in a dedicated test traveler for SMS testing."""
    payload = {
        "full_name": "Kavitha Raman",
        "email": "kavitha.sms@journex.internal",
        "phone_number": "+919876599001",
        "password": "ValidPassword123!"
    }
    res = client.post("/api/v1/auth/register", json=payload)
    assert res.status_code == 201
    token = res.get_json()["data"]["tokens"]["access_token"]
    user = User.query.filter_by(email=payload["email"]).first()
    return token, user

@pytest.fixture
def traveler_with_contacts(auth_traveler):
    """Setup traveler with 2 primary contacts and 1 invalid phone contact."""
    token, user = auth_traveler
    c1 = TrustedContact(
        user_id=user.id,
        contact_name="Amma (Mother)",
        phone_number="+919876599002",
        relationship="Parent",
        priority=1,
        is_primary=True,
        consent_status="ACCEPTED"
    )
    c2 = TrustedContact(
        user_id=user.id,
        contact_name="Appa (Father)",
        phone_number="+919876599003",
        relationship="Parent",
        priority=1,
        is_primary=True,
        consent_status="ACCEPTED"
    )
    db.session.add_all([c1, c2])
    db.session.commit()
    return token, user, [c1, c2]

# 1. Mock Provider Successful Dispatch
def test_mock_provider_successful_dispatch():
    provider = MockAlertProvider()
    res = provider.send_sms("+919876543210", "Test Emergency Alert")
    assert res["success"] is True
    assert res["status"] == "MOCK_LOGGED"
    assert res["real_sms_sent"] is False
    assert res["provider_message_id"].startswith("mock_sms_")
    assert res["is_mock"] is True

# 2. Provider Configuration Missing Fails Safely
def test_msg91_provider_configuration_missing(monkeypatch):
    monkeypatch.delenv("MSG91_AUTH_KEY", raising=False)
    monkeypatch.delenv("MSG91_TEMPLATE_ID", raising=False)

    provider = MSG91AlertProvider(auth_key="", template_id="")
    assert provider.is_configured() is False

    res = provider.send_sms("+919876543210", "Test Alert")
    assert res["success"] is False
    assert res["status"] == "FAILED"
    assert "not configured" in res["error"].lower()

# 3. Invalid Phone Number Handling
def test_invalid_phone_number_handling(client, auth_traveler):
    token, user = auth_traveler
    # Add contact with invalid phone number
    bad_contact = TrustedContact(
        user_id=user.id,
        contact_name="Broken Phone Contact",
        phone_number="12345", # Less than 10 digits
        relationship="Friend",
        priority=1,
        is_primary=True,
        consent_status="ACCEPTED"
    )
    db.session.add(bad_contact)
    db.session.commit()

    headers = {"Authorization": f"Bearer {token}"}
    res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
    assert res.status_code == 201
    dispatches = res.get_json()["data"]["dispatches"]
    assert len(dispatches) >= 1
    bad_dispatch = next(d for d in dispatches if d["contact_name"] == "Broken Phone Contact")
    assert bad_dispatch["status"] in ("DELIVERY_FAILED", "FAILED")
    assert "invalid" in bad_dispatch["error_message"].lower()

# 4. Multiple Trusted Contacts Dispatch
def test_multiple_trusted_contacts_dispatch(client, traveler_with_contacts):
    token, user, contacts = traveler_with_contacts
    headers = {"Authorization": f"Bearer {token}"}

    res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
    assert res.status_code == 201
    dispatches = res.get_json()["data"]["dispatches"]
    assert len(dispatches) == 2
    contact_names = {d["contact_name"] for d in dispatches}
    assert "Amma (Mother)" in contact_names
    assert "Appa (Father)" in contact_names

# 5. Partial Failure (One contact succeeds, one fails)
def test_partial_failure_one_succeeds_one_fails(client, traveler_with_contacts):
    token, user, contacts = traveler_with_contacts

    class PartialFailureProvider(MockAlertProvider):
        def send_sms(self, phone_number, message, template_variables=None):
            if "99002" in phone_number:
                return super().send_sms(phone_number, message, template_variables)
            return {
                "success": False,
                "provider_message_id": None,
                "status": "FAILED",
                "error": "Simulated contact network unreachable.",
                "is_mock": True
            }

    set_alert_provider(PartialFailureProvider())
    try:
        headers = {"Authorization": f"Bearer {token}"}
        res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
        assert res.status_code == 201
        dispatches = res.get_json()["data"]["dispatches"]
        assert len(dispatches) == 2
        success_d = next(d for d in dispatches if "99002" in d["contact_phone"])
        failed_d = next(d for d in dispatches if "99003" in d["contact_phone"])

        assert success_d["status"] in ("MOCK_LOGGED", "DELIVERED", "SENT")
        assert failed_d["status"] in ("FAILED", "DELIVERY_FAILED")
    finally:
        set_alert_provider(MockAlertProvider())

# 6. Provider Timeout Handling
def test_provider_timeout_handling():
    with patch("urllib.request.urlopen") as mock_url:
        import urllib.error
        mock_url.side_effect = urllib.error.URLError("Connection timed out after 5000ms")

        provider = MSG91AlertProvider(auth_key="test_key", template_id="test_tmpl")
        res = provider.send_sms("+919876543210", "SOS alert")
        assert res["success"] is False
        assert res["status"] == "FAILED"
        assert "timeout" in res["error"].lower()

# 7. Provider Gateway Rejection Handling
def test_provider_gateway_rejection_handling():
    with patch("urllib.request.urlopen") as mock_url:
        import io
        mock_resp = MagicMock()
        mock_resp.status = 400
        mock_resp.read.return_value = b'{"type": "error", "message": "Invalid template variable format"}'
        mock_resp.__enter__.return_value = mock_resp
        mock_url.return_value = mock_resp

        provider = MSG91AlertProvider(auth_key="test_key", template_id="test_tmpl")
        res = provider.send_sms("+919876543210", "SOS alert")
        assert res["success"] is False
        assert res["status"] == "FAILED"
        assert "Invalid template" in res["error"]

# 8. Controlled Retry Behavior
def test_retry_behavior_and_limit(client, auth_traveler):
    token, user = auth_traveler
    c = TrustedContact(
        user_id=user.id,
        contact_name="Retry Test Contact",
        phone_number="+919876588001",
        relationship="Guardian",
        priority=1,
        is_primary=True,
        consent_status="ACCEPTED"
    )
    db.session.add(c)
    db.session.commit()

    # Trigger failure initially
    set_alert_provider(MockAlertProvider(simulate_failure=True))
    headers = {"Authorization": f"Bearer {token}"}
    res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
    event_id = res.get_json()["data"]["id"]

    # Now restore healthy provider and retry
    set_alert_provider(MockAlertProvider(simulate_failure=False))
    retry_res = client.post(f"/api/v1/emergency-events/{event_id}/retry", headers=headers)
    assert retry_res.status_code == 200
    assert retry_res.get_json()["data"]["retried_count"] == 1

# 9. Duplicate Dispatch Prevention (Idempotency)
def test_duplicate_dispatch_prevention(client, traveler_with_contacts):
    token, user, contacts = traveler_with_contacts
    headers = {"Authorization": f"Bearer {token}"}
    action_id = "unique-action-id-12345"

    res1 = client.post("/api/v1/emergency-events", headers=headers, json={
        "trigger_type": "MANUAL_SOS",
        "client_action_id": action_id
    })
    assert res1.status_code == 201
    event_id_1 = res1.get_json()["data"]["id"]

    # Retry same action ID
    res2 = client.post("/api/v1/emergency-events", headers=headers, json={
        "trigger_type": "MANUAL_SOS",
        "client_action_id": action_id
    })
    assert res2.status_code == 201
    event_id_2 = res2.get_json()["data"]["id"]
    assert event_id_1 == event_id_2

    # Verify no duplicate dispatch rows created
    count = EmergencyAlertDispatch.query.filter_by(emergency_event_id=event_id_1).count()
    assert count == 2

# 10. Webhook Signature Validation
def test_webhook_signature_validation(client, monkeypatch):
    monkeypatch.setenv("MSG91_WEBHOOK_SECRET", "super_secret_webhook_token")

    # Invalid secret token
    res = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "wrong_token"},
        json={"request_id": "test_req", "status": "delivered"}
    )
    assert res.status_code == 403

    # Valid secret token
    res_valid = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "super_secret_webhook_token"},
        json={"request_id": "nonexistent_req", "status": "delivered"}
    )
    assert res_valid.status_code == 200
    assert res_valid.get_json()["data"]["updated"] is False

# 11. Duplicate Webhook Handling (Idempotency)
def test_duplicate_webhook_handling_idempotency(client, auth_traveler, monkeypatch):
    monkeypatch.setenv("MSG91_WEBHOOK_SECRET", "valid_secret")
    token, user = auth_traveler

    # Create active event & dispatch with a known provider message ID
    event = EmergencyEvent(user_id=user.id, trigger_type="MANUAL_SOS", status="ACTIVE")
    db.session.add(event)
    db.session.flush()

    dispatch = EmergencyAlertDispatch(
        emergency_event_id=event.id,
        contact_name="Webhook Contact",
        contact_phone="+919876543210",
        channel="SMS",
        status="SENT",
        provider_message_id="msg91_req_unique_9988"
    )
    db.session.add(dispatch)
    db.session.commit()

    # First webhook callback -> Updates to DELIVERY_CONFIRMED
    res1 = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "valid_secret"},
        json={"request_id": "msg91_req_unique_9988", "status": "delivered"}
    )
    assert res1.status_code == 200
    assert res1.get_json()["data"]["updated"] is True
    assert res1.get_json()["data"]["status"] == "DELIVERY_CONFIRMED"

    # Second duplicate webhook callback -> Returns idempotent success without re-touching
    res2 = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "valid_secret"},
        json={"request_id": "msg91_req_unique_9988", "status": "delivered"}
    )
    assert res2.status_code == 200
    assert res2.get_json()["data"]["updated"] is False
    assert "idempotent" in res2.get_json()["data"]["reason"].lower()

# 12. Correct Delivery Status Transitions
def test_correct_delivery_status_transitions(client, auth_traveler, monkeypatch):
    monkeypatch.setenv("MSG91_WEBHOOK_SECRET", "valid_secret")
    token, user = auth_traveler

    event = EmergencyEvent(user_id=user.id, trigger_type="MANUAL_SOS", status="ACTIVE")
    db.session.add(event)
    db.session.flush()

    dispatch = EmergencyAlertDispatch(
        emergency_event_id=event.id,
        contact_name="Transition Contact",
        contact_phone="+919876543210",
        channel="SMS",
        status="ALERT_QUEUED",
        provider_message_id="msg91_transition_123"
    )
    db.session.add(dispatch)
    db.session.commit()

    # Provider reports failure
    res_fail = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "valid_secret"},
        json={"request_id": "msg91_transition_123", "status": "failed", "reason": "DND active on recipient"}
    )
    assert res_fail.status_code == 200
    db.session.refresh(dispatch)
    assert dispatch.status == "DELIVERY_FAILED"
    assert "DND active" in dispatch.error_message

# 13. Zero API Key Leakage
def test_no_api_key_leakage_in_errors_or_dispatches(client, traveler_with_contacts, monkeypatch):
    secret_key = "MSG91_SUPER_SECRET_AUTH_KEY_NEVER_LEAK"
    monkeypatch.setenv("MSG91_AUTH_KEY", secret_key)
    monkeypatch.setenv("MSG91_TEMPLATE_ID", "test_tmpl")
    monkeypatch.setenv("ALERT_PROVIDER_TYPE", "MSG91")

    token, user, contacts = traveler_with_contacts
    headers = {"Authorization": f"Bearer {token}"}

    # Simulate network error with MSG91
    with patch("urllib.request.urlopen") as mock_url:
        import urllib.error
        mock_url.side_effect = urllib.error.HTTPError("https://control.msg91.com", 401, "Unauthorized", {}, None)

        res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
        response_text = res.get_data(as_text=True)

        # Assert secret key is nowhere in JSON response
        assert secret_key not in response_text

        # Assert secret key is nowhere in database dispatch records
        dispatches = EmergencyAlertDispatch.query.all()
        for d in dispatches:
            assert secret_key not in (d.error_message or "")
            assert secret_key not in (d.message_content or "")
