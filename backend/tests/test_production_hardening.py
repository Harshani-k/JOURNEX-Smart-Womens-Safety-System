"""
Production hardening regression tests for JOURNEX:
- Explicit non-wildcard CORS required in production (no "*" default)
- Persistent shared rate-limit storage (e.g. Redis) required in production (no memory://)
- User-scoped delay detection sweep (/journeys/detect-delayed)
- Parent role forbidden from USER-only /checkins/detect-missed
- ML RiskPredictor timezone correctness across UTC, Asia/Kolkata, and midnight boundaries
"""

import pytest
from datetime import datetime, timedelta, timezone

from app import create_app
from app.extensions import db
from app.ml.predictor import risk_predictor
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.config import BaseConfig, DevelopmentConfig, ProductionConfig


def _register(client, email, phone, role="USER"):
    res = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": f"Hardening {role}",
            "email": email,
            "phone_number": phone,
            "password": "StrongPassword123!",
            "role": role,
        },
    )
    assert res.status_code == 201
    return res.get_json()["data"]


def test_base_config_has_no_wildcard_cors_default():
    assert "*" not in BaseConfig.CORS_ORIGINS
    assert "*" not in DevelopmentConfig.CORS_ORIGINS
    assert "*" not in ProductionConfig.CORS_ORIGINS


def test_production_rejects_wildcard_cors_and_memory_ratelimit(monkeypatch):
    monkeypatch.setattr(ProductionConfig, "SQLALCHEMY_DATABASE_URI", "sqlite:///:memory:")
    monkeypatch.setattr(ProductionConfig, "SECRET_KEY", "strong-prod-secret-value-123")
    monkeypatch.setattr(ProductionConfig, "JWT_SECRET_KEY", "strong-prod-jwt-value-456")

    # Wildcard CORS rejected
    monkeypatch.setattr(ProductionConfig, "CORS_ORIGINS", ["*"])
    monkeypatch.setattr(ProductionConfig, "RATELIMIT_STORAGE_URI", "redis://localhost:6379/0")
    with pytest.raises(RuntimeError, match="CORS_ORIGINS"):
        create_app("production")

    # Empty CORS rejected
    monkeypatch.setattr(ProductionConfig, "CORS_ORIGINS", [])
    with pytest.raises(RuntimeError, match="CORS_ORIGINS"):
        create_app("production")

    # memory:// rate-limit URI rejected
    monkeypatch.setattr(ProductionConfig, "CORS_ORIGINS", ["https://app.journex.org"])
    monkeypatch.setattr(ProductionConfig, "RATELIMIT_STORAGE_URI", "memory://")
    with pytest.raises(RuntimeError, match="RATELIMIT_STORAGE_URI"):
        create_app("production")

    # Empty rate-limit URI rejected
    monkeypatch.setattr(ProductionConfig, "RATELIMIT_STORAGE_URI", "")
    with pytest.raises(RuntimeError, match="RATELIMIT_STORAGE_URI"):
        create_app("production")


def test_detect_delayed_is_scoped_to_authenticated_user(client):
    u1 = _register(client, "delay.u1@journex.internal", "+919876511101")
    u2 = _register(client, "delay.u2@journex.internal", "+919876511102")
    now = datetime.now(timezone.utc)

    j1 = Journey(
        user_id=u1["user"]["id"],
        journey_title="User 1 Trip",
        start_location_name="A", start_location_address="A addr",
        destination_name="B", destination_address="B addr",
        planned_start_time=now - timedelta(hours=2),
        expected_arrival_time=now - timedelta(minutes=30),
        status="ACTIVE",
        is_delayed=False,
    )
    j2 = Journey(
        user_id=u2["user"]["id"],
        journey_title="User 2 Trip",
        start_location_name="C", start_location_address="C addr",
        destination_name="D", destination_address="D addr",
        planned_start_time=now - timedelta(hours=2),
        expected_arrival_time=now - timedelta(minutes=30),
        status="ACTIVE",
        is_delayed=False,
    )
    db.session.add_all([j1, j2])
    db.session.commit()

    resp = client.post(
        "/api/v1/journeys/detect-delayed",
        headers={"Authorization": f"Bearer {u1['tokens']['access_token']}"},
    )
    assert resp.status_code == 200
    assert resp.get_json()["data"]["delayed_count"] == 1

    db.session.refresh(j1)
    db.session.refresh(j2)
    assert j1.is_delayed is True
    assert j2.is_delayed is False


def test_parent_role_forbidden_from_user_detect_missed(client):
    parent = _register(client, "parent.missed@journex.internal", "+919876511199", role="PARENT")
    resp = client.post(
        "/api/v1/checkins/detect-missed",
        headers={"Authorization": f"Bearer {parent['tokens']['access_token']}"},
    )
    assert resp.status_code == 403


def _build_journey_with_fixes(user_id: int, ref_time: datetime) -> Journey:
    journey = Journey(
        user_id=user_id,
        journey_title="TZ Test Trip",
        start_location_name="A", start_location_address="A",
        start_latitude=11.0, start_longitude=77.0,
        destination_name="B", destination_address="B",
        destination_latitude=11.02, destination_longitude=77.0,
        planned_start_time=ref_time - timedelta(minutes=15),
        expected_arrival_time=ref_time + timedelta(minutes=30),
        status="ACTIVE",
    )
    db.session.add(journey)
    db.session.flush()
    db.session.add_all([
        JourneyLocation(journey_id=journey.id, latitude=11.005, longitude=77.0, accuracy=10.0, recorded_at=ref_time - timedelta(seconds=30)),
        JourneyLocation(journey_id=journey.id, latitude=11.006, longitude=77.0, accuracy=10.0, recorded_at=ref_time),
    ])
    db.session.commit()
    return journey


@pytest.mark.parametrize(
    "utc_hour,utc_min,tz_name,expected_is_night",
    [
        # UTC midnight boundaries
        (21, 59, "UTC", 0),
        (22, 0, "UTC", 1),
        (23, 59, "UTC", 1),
        (0, 0, "UTC", 1),
        (5, 59, "UTC", 1),
        (6, 0, "UTC", 0),
        # Asia/Kolkata (UTC+05:30):
        # 16:29 UTC == 21:59 IST -> day (0)
        (16, 29, "Asia/Kolkata", 0),
        # 16:30 UTC == 22:00 IST -> night (1)
        (16, 30, "Asia/Kolkata", 1),
        # 18:30 UTC == 00:00 IST (midnight boundary) -> night (1)
        (18, 30, "Asia/Kolkata", 1),
        # 00:29 UTC == 05:59 IST -> night (1)
        (0, 29, "Asia/Kolkata", 1),
        # 00:30 UTC == 06:00 IST -> day (0)
        (0, 30, "Asia/Kolkata", 0),
        # 02:00 UTC == 07:30 IST -> day (0) even though UTC hour is 2
        (2, 0, "Asia/Kolkata", 0),
    ],
)
def test_night_journey_timezone_and_midnight_boundaries(client, utc_hour, utc_min, tz_name, expected_is_night):
    u = _register(client, f"tz_{utc_hour}_{utc_min}_{tz_name.replace('/', '_')}@journex.internal", f"+9198{utc_hour:02d}{utc_min:02d}{expected_is_night}1234"[:13])
    ref_time = datetime(2026, 12, 27, utc_hour, utc_min, 0, tzinfo=timezone.utc)
    journey = _build_journey_with_fixes(u["user"]["id"], ref_time)

    features, is_insufficient = risk_predictor.extract_features(
        journey,
        reference_time=ref_time,
        tz_name=tz_name,
    )
    assert is_insufficient is False
    assert features["is_night_journey"] == expected_is_night


def test_invalid_timezone_falls_back_safely_to_utc(client):
    u = _register(client, "tz.invalid@journex.internal", "+919876511999")
    ref_time = datetime(2026, 12, 27, 23, 0, 0, tzinfo=timezone.utc)
    journey = _build_journey_with_fixes(u["user"]["id"], ref_time)

    features, _ = risk_predictor.extract_features(
        journey,
        reference_time=ref_time,
        tz_name="Invalid/Timezone_Name",
    )
    assert features["is_night_journey"] == 1
