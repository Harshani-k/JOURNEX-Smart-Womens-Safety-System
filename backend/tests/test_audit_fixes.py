"""
Targeted regression tests added during the JOURNEX Final Technical Audit.
Covers security hardening, mock-dispatch safety, pagination bounds, coordinate edge cases,
and end-to-end backend integration lifecycle (using MockAlertProvider — zero real SMS).
"""

import pytest
from datetime import datetime, timezone, timedelta

from app import create_app
from app.extensions import db
from app.ml.predictor import risk_predictor
from app.models.checkin import CheckIn
from app.models.emergency_alert_dispatch import EmergencyAlertDispatch
from app.models.emergency_event import EmergencyEvent
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.models.trusted_contact import TrustedContact
from app.models.user import User
from app.services.alert_provider import MockAlertProvider, set_alert_provider
from app.services.checkin_service import CheckinService


def test_webhook_fails_closed_when_secret_unset(client, monkeypatch):
    monkeypatch.delenv("MSG91_WEBHOOK_SECRET", raising=False)
    res = client.post(
        "/api/v1/emergency-events/webhook/msg91",
        headers={"X-MSG91-Signature": "journex_webhook_secret_key"},
        json={"request_id": "any_id", "status": "delivered"},
    )
    assert res.status_code == 403


def test_retry_failed_dispatch_mock_does_not_set_cellular_timestamps(client):
    reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Audit Retry Traveler",
            "email": "audit.retry@journex.internal",
            "phone_number": "+919876501111",
            "password": "StrongPassword123!",
        },
    )
    assert reg.status_code == 201
    token = reg.get_json()["data"]["tokens"]["access_token"]
    user = User.query.filter_by(email="audit.retry@journex.internal").first()

    contact = TrustedContact(
        user_id=user.id,
        contact_name="Audit Guardian",
        phone_number="+919876501112",
        relationship="Parent",
        priority=1,
        is_primary=True,
        consent_status="ACCEPTED",
    )
    db.session.add(contact)
    db.session.commit()

    headers = {"Authorization": f"Bearer {token}"}
    set_alert_provider(MockAlertProvider(simulate_failure=True))
    try:
        res = client.post("/api/v1/emergency-events", headers=headers, json={"trigger_type": "MANUAL_SOS"})
        assert res.status_code == 201
        event_id = res.get_json()["data"]["id"]
    finally:
        set_alert_provider(MockAlertProvider(simulate_failure=False))

    retry = client.post(f"/api/v1/emergency-events/{event_id}/retry", headers=headers)
    assert retry.status_code == 200
    assert retry.get_json()["data"]["retried_count"] == 1

    dispatch = EmergencyAlertDispatch.query.filter_by(emergency_event_id=event_id).first()
    assert dispatch.status == "MOCK_LOGGED"
    assert dispatch.sent_at is None
    assert dispatch.delivered_at is None


def test_parent_history_clamps_per_page(client):
    user_reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Audit Ward",
            "email": "audit.ward@journex.internal",
            "phone_number": "+919876502221",
            "password": "StrongPassword123!",
            "role": "USER",
        },
    )
    parent_reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Audit Parent",
            "email": "audit.parent@journex.internal",
            "phone_number": "+919876502222",
            "password": "StrongPassword123!",
            "role": "PARENT",
        },
    )
    user_token = user_reg.get_json()["data"]["tokens"]["access_token"]
    parent_token = parent_reg.get_json()["data"]["tokens"]["access_token"]
    user_id = user_reg.get_json()["data"]["user"]["id"]

    contact_res = client.post(
        "/api/v1/contacts",
        headers={"Authorization": f"Bearer {user_token}"},
        json={
            "contact_name": "Audit Parent",
            "phone_number": "+919876502222",
            "relationship": "Parent",
            "priority": 1,
            "is_primary": True,
        },
    )
    assert contact_res.status_code == 201
    invite_code = contact_res.get_json()["data"]["invite_code"]

    link_res = client.post(
        "/api/v1/parent/link",
        headers={"Authorization": f"Bearer {parent_token}"},
        json={"invite_code": invite_code},
    )
    assert link_res.status_code == 200

    hist = client.get(
        f"/api/v1/parent/linked-users/{user_id}/history?page=0&per_page=5000",
        headers={"Authorization": f"Bearer {parent_token}"},
    )
    assert hist.status_code == 200
    data = hist.get_json()["data"]
    assert data["page"] == 1
    assert data["per_page"] == 50


def test_production_guard_rejects_default_secrets(monkeypatch):
    monkeypatch.delenv("SECRET_KEY", raising=False)
    monkeypatch.delenv("JWT_SECRET_KEY", raising=False)
    with pytest.raises(RuntimeError):
        create_app("production")


def test_risk_predictor_accepts_zero_coordinates(client):
    reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Equator Traveler",
            "email": "equator@journex.internal",
            "phone_number": "+919876503331",
            "password": "StrongPassword123!",
        },
    )
    user_id = reg.get_json()["data"]["user"]["id"]
    now = datetime.now(timezone.utc)
    journey = Journey(
        user_id=user_id,
        journey_title="Equator Test",
        start_location_name="Origin",
        start_location_address="0,0",
        start_latitude=0.0,
        start_longitude=0.0,
        destination_name="Dest",
        destination_address="0.01,0",
        destination_latitude=0.01,
        destination_longitude=0.0,
        planned_start_time=now - timedelta(minutes=5),
        expected_arrival_time=now + timedelta(minutes=25),
        status="ACTIVE",
    )
    db.session.add(journey)
    db.session.flush()
    db.session.add_all([
        JourneyLocation(journey_id=journey.id, latitude=0.005, longitude=0.0, accuracy=10.0, recorded_at=now - timedelta(seconds=30)),
        JourneyLocation(journey_id=journey.id, latitude=0.006, longitude=0.0, accuracy=10.0, recorded_at=now),
    ])
    db.session.commit()

    features, is_insufficient = risk_predictor.extract_features(journey)
    assert is_insufficient is False
    assert features["journey_progress_pct"] > 50.0


def test_end_to_end_journey_missed_checkin_escalation_and_parent_visibility(client):
    user_reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "E2E Traveler",
            "email": "e2e.traveler@journex.internal",
            "phone_number": "+919876504441",
            "password": "StrongPassword123!",
            "role": "USER",
        },
    )
    parent_reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "E2E Parent",
            "email": "e2e.parent@journex.internal",
            "phone_number": "+919876504442",
            "password": "StrongPassword123!",
            "role": "PARENT",
        },
    )
    user_headers = {"Authorization": f"Bearer {user_reg.get_json()['data']['tokens']['access_token']}"}
    parent_headers = {"Authorization": f"Bearer {parent_reg.get_json()['data']['tokens']['access_token']}"}

    c_res = client.post(
        "/api/v1/contacts",
        headers=user_headers,
        json={
            "contact_name": "E2E Parent",
            "phone_number": "+919876504442",
            "relationship": "Parent",
            "priority": 1,
            "is_primary": True,
        },
    )
    invite = c_res.get_json()["data"]["invite_code"]
    assert client.post("/api/v1/parent/link", headers=parent_headers, json={"invite_code": invite}).status_code == 200

    now = datetime.now(timezone.utc)
    j_res = client.post(
        "/api/v1/journeys",
        headers=user_headers,
        json={
            "journey_title": "Evening Campus Return",
            "start_location_name": "PSG Tech",
            "start_location_address": "Peelamedu, Coimbatore",
            "start_latitude": 11.0247,
            "start_longitude": 77.0028,
            "destination_name": "Gandhipuram",
            "destination_address": "Gandhipuram, Coimbatore",
            "destination_latitude": 11.0168,
            "destination_longitude": 76.9558,
            "planned_start_time": now.isoformat(),
            "expected_arrival_time": (now + timedelta(minutes=30)).isoformat(),
        },
    )
    assert j_res.status_code == 201
    journey_id = j_res.get_json()["data"]["id"]
    assert client.post(f"/api/v1/journeys/{journey_id}/start", headers=user_headers).status_code == 200

    # Schedule check-in with deadline in the past to simulate missed grace window
    ci = CheckIn(
        journey_id=journey_id,
        user_id=user_reg.get_json()["data"]["user"]["id"],
        scheduled_at=now - timedelta(minutes=10),
        deadline_at=now - timedelta(minutes=2),
        status="SCHEDULED",
    )
    db.session.add(ci)
    db.session.commit()

    missed_count = CheckinService.detect_missed_checkins(reference_time=now, user_id=ci.user_id)
    assert missed_count == 1
    ev = EmergencyEvent.query.filter_by(journey_id=journey_id, trigger_type="MISSED_CHECKIN_ESCALATION").first()
    assert ev is not None
    assert ev.status == "ACTIVE"

    dash = client.get("/api/v1/parent/dashboard", headers=parent_headers)
    assert dash.status_code == 200
    assert dash.get_json()["data"]["overall_status"] == "EMERGENCY"

    # Cancel emergency & complete journey
    assert client.post(
        f"/api/v1/emergency-events/{ev.id}/cancel",
        headers=user_headers,
        json={"cancellation_reason": "Reached safely"},
    ).status_code == 200
    assert client.post(f"/api/v1/journeys/{journey_id}/complete", headers=user_headers).status_code == 200

    dash_after = client.get("/api/v1/parent/dashboard", headers=parent_headers)
    assert dash_after.status_code == 200
    assert dash_after.get_json()["data"]["overall_status"] == "SAFE"
