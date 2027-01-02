from datetime import datetime, timedelta, timezone
from app.extensions import db
from app.models.user import User
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.models.emergency_event import EmergencyEvent
from app.routes.tracking import generate_tracking_token


def test_public_live_tracking_link_and_html(client, app):
    with app.app_context():
        user = User(
            full_name="Priya",
            email="track@example.com",
            phone_number="+919876543211",
            password_hash="hashed",
            role="USER",
        )
        db.session.add(user)
        db.session.flush()

        now = datetime.now(timezone.utc)
        journey = Journey(
            user_id=user.id,
            journey_title="Evening Commute",
            start_location_name="Origin",
            start_location_address="Gandhipuram, Coimbatore",
            start_latitude=11.0168,
            start_longitude=76.9558,
            destination_name="RS Puram",
            destination_address="RS Puram, Coimbatore",
            destination_latitude=11.0100,
            destination_longitude=76.9500,
            planned_start_time=now,
            expected_arrival_time=now + timedelta(minutes=30),
            status="ACTIVE",
        )
        db.session.add(journey)
        db.session.flush()

        loc = JourneyLocation(
            journey_id=journey.id,
            latitude=11.0168,
            longitude=76.9558,
            accuracy=8.0,
            speed=6.0,
            recorded_at=now,
        )
        db.session.add(loc)
        db.session.commit()

        token = generate_tracking_token(journey.id, user.id)

    # JSON telemetry endpoint
    res = client.get(f"/api/v1/public/track/{token}")
    assert res.status_code == 200
    body = res.get_json()
    assert body["success"] is True
    assert body["data"]["destination"] == "RS Puram"
    assert body["data"]["location"]["latitude"] == 11.0168

    # Leaflet HTML page
    html_res = client.get(f"/track/{token}")
    assert html_res.status_code == 200
    assert b"leaflet" in html_res.data
    assert b"JOURNEX Live Safety Tracker" in html_res.data

    # Authenticated share-link endpoint returns 24h (86400s) token
    from flask_jwt_extended import create_access_token
    with app.app_context():
        uid = journey.user_id if journey in db.session else 1
        user_jwt = create_access_token(identity=str(uid), additional_claims={"role": "USER"})
    share_res = client.get(
        f"/api/v1/journeys/1/share-link",
        headers={"Authorization": f"Bearer {user_jwt}"},
    )
    assert share_res.status_code == 200
    assert share_res.get_json()["data"]["expires_in_seconds"] == 86400
    assert share_res.get_json()["data"]["expires_in_hours"] == 24

    # Invalid token rejected
    bad_res = client.get("/api/v1/public/track/invalid-token")
    assert bad_res.status_code == 400


def test_ml_feedback_endpoint_records_outcome(client, app):
    with app.app_context():
        user = User(
            full_name="Meera",
            email="feedback@example.com",
            phone_number="+919876543212",
            password_hash="hashed",
            role="USER",
        )
        db.session.add(user)
        db.session.flush()
        event = EmergencyEvent(
            user_id=user.id,
            trigger_type="MANUAL_SOS",
            status="ACTIVE",
        )
        db.session.add(event)
        db.session.commit()
        user_id = user.id
        event_id = event.id

    from flask_jwt_extended import create_access_token
    with app.app_context():
        token = create_access_token(identity=str(user_id), additional_claims={"role": "USER"})

    res = client.post(
        f"/api/v1/emergency-events/{event_id}/feedback",
        json={"outcome": "FALSE_ALARM", "notes": "Accidental pocket press"},
        headers={"Authorization": f"Bearer {token}"},
    )
    assert res.status_code == 200
    data = res.get_json()
    assert data["success"] is True
    assert data["data"]["outcome"] == "FALSE_ALARM"
