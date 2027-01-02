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
