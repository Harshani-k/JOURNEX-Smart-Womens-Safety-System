from app.extensions import db
from app.models.user import User


def test_forgot_password_uses_gmail_smtp_when_configured(client, app, monkeypatch):
    with app.app_context():
        user = User(
            full_name="Ananya",
            email="ananya.gmail@example.com",
            phone_number="+919876543299",
            password_hash="hashed",
            role="USER",
        )
        db.session.add(user)
        db.session.commit()

    sent_emails = []

    class FakeGmailProvider:
        def send_otp_email(self, recipient_email, otp_code, full_name="Traveler"):
            sent_emails.append((recipient_email, otp_code, full_name))
            return {"success": True, "provider_message_id": "gmail_smtp"}

    monkeypatch.setattr(
        "app.services.password_reset_service.get_gmail_otp_provider",
        lambda: FakeGmailProvider(),
    )
    monkeypatch.setattr(
        "app.services.password_reset_service.get_otp_sms_provider",
        lambda: None,
    )

    res = client.post(
        "/api/v1/auth/forgot-password/request-otp",
        json={"phone_number": "+919876543299", "role": "USER"},
    )
    assert res.status_code == 200
    assert len(sent_emails) == 1
    assert sent_emails[0][0] == "ananya.gmail@example.com"
    assert len(sent_emails[0][1]) == 6


def test_direct_sim_verify_issues_reset_token_and_resets_password(client, app):
    with app.app_context():
        user = User(
            full_name="Ananya",
            email="simreset@example.com",
            phone_number="+919788489198",
            password_hash="old_hash",
            role="USER",
        )
        db.session.add(user)
        db.session.commit()

    sim_res = client.post(
        "/api/v1/auth/forgot-password/sim-verify",
        json={"phone_number": "+919788489198", "role": "USER"},
    )
    assert sim_res.status_code == 200
    sim_data = sim_res.get_json()["data"]
    assert sim_data["verified"] is True
    reset_token = sim_data["reset_token"]

    reset_res = client.post(
        "/api/v1/auth/forgot-password/reset-password",
        json={
            "phone_number": "+919788489198",
            "reset_token": reset_token,
            "new_password": "NewStrongPassword@123",
            "confirm_password": "NewStrongPassword@123",
            "role": "USER",
        },
    )
    assert reset_res.status_code == 200
    assert reset_res.get_json()["success"] is True
