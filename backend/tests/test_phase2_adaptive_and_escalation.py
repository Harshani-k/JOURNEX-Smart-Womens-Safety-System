from datetime import datetime, timedelta, timezone
from app.extensions import db
from app.models.user import User
from app.models.trusted_contact import TrustedContact
from app.models.journey import Journey
from app.models.emergency_event import EmergencyEvent
from app.services.checkin_scheduler import CheckinScheduler
from app.services.emergency_service import EmergencyService


def test_adaptive_checkin_tightens_for_night_and_high_risk(app):
    with app.app_context():
        now_day_utc = datetime(2026, 12, 27, 6, 0, tzinfo=timezone.utc)  # 11:30 IST (day)
        now_night_utc = datetime(2026, 12, 27, 17, 30, tzinfo=timezone.utc)  # 23:00 IST (night)

        journey = Journey(
            id=1,
            user_id=1,
            journey_title="Long Commute",
            start_location_name="A",
            destination_name="B",
            planned_start_time=now_day_utc,
            expected_arrival_time=now_day_utc + timedelta(hours=3),
            status="ACTIVE",
            is_delayed=False,
        )

        # Day + LOW risk -> 15 min default
        assert CheckinScheduler.compute_interval_minutes(
            journey, current_time=now_day_utc, risk_level="LOW", tz_name="Asia/Kolkata"
        ) == 15

        # Night + LOW risk (not delayed) -> capped at 10 mins
        night_journey = Journey(
            id=2,
            user_id=1,
            journey_title="Night Commute",
            start_location_name="A",
            destination_name="B",
            planned_start_time=now_night_utc,
            expected_arrival_time=now_night_utc + timedelta(hours=3),
            status="ACTIVE",
            is_delayed=False,
        )
        assert CheckinScheduler.compute_interval_minutes(
            night_journey, current_time=now_night_utc, risk_level="LOW", tz_name="Asia/Kolkata"
        ) == 10

        # Day + HIGH or CRITICAL risk -> shortened to 5 mins
        assert CheckinScheduler.compute_interval_minutes(
            journey, current_time=now_day_utc, risk_level="HIGH", tz_name="Asia/Kolkata"
        ) == 5
        assert CheckinScheduler.compute_interval_minutes(
            journey, current_time=now_day_utc, risk_level="CRITICAL", tz_name="Asia/Kolkata"
        ) == 5


def test_auto_escalate_overdue_emergency_events(app):
    with app.app_context():
        user = User(
            full_name="Test Traveler",
            email="autoesc@example.com",
            phone_number="+919876543210",
            password_hash="hashed",
            role="USER",
        )
        db.session.add(user)
        db.session.flush()

        c1 = TrustedContact(user_id=user.id, contact_name="Mom", phone_number="+919800000001", relationship="Mother", priority=1, is_primary=True)
        c2 = TrustedContact(user_id=user.id, contact_name="Dad", phone_number="+919800000002", relationship="Father", priority=2, is_primary=False)
        db.session.add_all([c1, c2])
        db.session.flush()

        old_trigger = datetime.now(timezone.utc) - timedelta(minutes=5)
        event = EmergencyEvent(
            user_id=user.id,
            trigger_type="MANUAL_SOS",
            status="ACTIVE",
            trigger_timestamp=old_trigger,
            current_escalation_level=1,
            max_escalation_level=3,
        )
        db.session.add(event)
        db.session.commit()

        escalated = EmergencyService.auto_escalate_overdue_events(escalation_interval_seconds=180)
        assert escalated == 1

        refreshed = db.session.get(EmergencyEvent, event.id)
        assert refreshed.current_escalation_level == 2
