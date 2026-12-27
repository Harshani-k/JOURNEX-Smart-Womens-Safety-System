"""
JOURNEX - Password Reset & OTP Integration Tests
Covers secure OTP generation, MSG91 delivery enforcement, 5-minute expiry,
resend cooldown, attempt limiting, rate limiting, scrypt password update,
OTP invalidation, and JWT access/refresh token revocation.
"""

import json
import logging
import urllib.error
from datetime import datetime, timedelta, timezone
from unittest.mock import MagicMock, patch

from app import create_app
from app.extensions import db
from app.models.password_reset_otp import PasswordResetOTP
from app.models.user import User
from app.services.alert_provider import MockAlertProvider, set_alert_provider


def _register_user(client, phone="9876543210", email="resetuser@journex.org", role="USER", password="OldPassword@123"):
    resp = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Reset Tester",
            "email": email,
            "phone_number": phone,
            "password": password,
            "role": role,
        },
    )
    assert resp.status_code == 201
    return resp.get_json()["data"]


def _configure_msg91(monkeypatch):
    monkeypatch.setenv("ALERT_PROVIDER_TYPE", "MSG91")
    monkeypatch.setenv("MSG91_AUTH_KEY", "test_real_msg91_auth_key")
    monkeypatch.setenv("MSG91_TEMPLATE_ID", "test_dlt_otp_template_id")
    set_alert_provider(None)


def _mock_msg91_success(captured_payloads):
    def _fake_urlopen(req, timeout=5):
        payload = json.loads(req.data.decode("utf-8"))
        captured_payloads.append({"headers": dict(req.header_items()), "payload": payload})
        mock_resp = MagicMock()
        mock_resp.status = 200
        mock_resp.read.return_value = json.dumps(
            {"type": "success", "request_id": "msg91_otp_req_001"}
        ).encode("utf-8")
        mock_resp.__enter__ = lambda s: mock_resp
        mock_resp.__exit__ = lambda s, *args: None
        return mock_resp

    return _fake_urlopen


def test_request_otp_validates_mobile_number(client):
    resp = client.post("/api/v1/auth/forgot-password/request-otp", json={"phone_number": "12345"})
    assert resp.status_code == 400
    body = resp.get_json()
    assert body["success"] is False
    assert "10-digit" in body["message"]


def test_request_otp_unregistered_number_does_not_enumerate_account(client, monkeypatch):
    _configure_msg91(monkeypatch)
    with patch("urllib.request.urlopen") as mock_url:
        resp = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9999988888"},
        )
    assert resp.status_code == 200
    body = resp.get_json()
    assert body["success"] is True
    assert "No registered account" not in body["message"]
    assert PasswordResetOTP.query.count() == 0
    mock_url.assert_not_called()


def test_request_otp_enforces_role_separation_without_enumerating(client, monkeypatch):
    _configure_msg91(monkeypatch)
    _register_user(client, phone="9876543211", email="parentreset@journex.org", role="PARENT")

    with patch("urllib.request.urlopen") as mock_url:
        resp = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543211", "role": "USER"},
        )
    assert resp.status_code == 200
    assert resp.get_json()["success"] is True
    assert PasswordResetOTP.query.count() == 0
    mock_url.assert_not_called()


def test_request_otp_fails_when_sms_not_configured_never_simulates(client, monkeypatch):
    _register_user(client, phone="9876543212", email="nosms@journex.org")
    set_alert_provider(None)

    # Case 1: MOCK provider active
    monkeypatch.setenv("ALERT_PROVIDER_TYPE", "MOCK")
    monkeypatch.delenv("MSG91_AUTH_KEY", raising=False)
    monkeypatch.delenv("MSG91_TEMPLATE_ID", raising=False)

    resp_mock = client.post(
        "/api/v1/auth/forgot-password/request-otp",
        json={"phone_number": "9876543212"},
    )
    assert resp_mock.status_code == 503
    assert "not configured" in resp_mock.get_json()["message"].lower()

    # Case 2: MSG91 selected but placeholder/missing credentials
    monkeypatch.setenv("ALERT_PROVIDER_TYPE", "MSG91")
    monkeypatch.setenv("MSG91_AUTH_KEY", "replace_with_msg91_auth_key")
    monkeypatch.setenv("MSG91_TEMPLATE_ID", "replace_with_dlt_approved_flow_template_id")

    resp_placeholder = client.post(
        "/api/v1/auth/forgot-password/request-otp",
        json={"phone_number": "9876543212"},
    )
    assert resp_placeholder.status_code == 503
    assert "not configured" in resp_placeholder.get_json()["message"].lower()

    # Case 3: Explicit MockAlertProvider override is also refused for OTP
    set_alert_provider(MockAlertProvider())
    try:
        resp_override = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543212"},
        )
        assert resp_override.status_code == 503
    finally:
        set_alert_provider(None)

    assert PasswordResetOTP.query.count() == 0


def test_request_otp_gateway_failure_does_not_claim_sent(client, monkeypatch):
    _register_user(client, phone="9876543213", email="gwfail@journex.org")
    _configure_msg91(monkeypatch)

    with patch(
        "urllib.request.urlopen",
        side_effect=urllib.error.URLError("Connection refused"),
    ):
        resp = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543213"},
        )

    assert resp.status_code == 503
    assert resp.get_json()["success"] is False
    assert "unable to deliver otp" in resp.get_json()["message"].lower()
    assert PasswordResetOTP.query.count() == 0


def test_request_otp_msg91_success_hashes_otp_and_never_exposes_or_logs(client, monkeypatch, caplog):
    _register_user(client, phone="9876543214", email="otpgen@journex.org")
    _configure_msg91(monkeypatch)
    captured = []

    with caplog.at_level(logging.DEBUG):
        with patch("urllib.request.urlopen", side_effect=_mock_msg91_success(captured)):
            resp = client.post(
                "/api/v1/auth/forgot-password/request-otp",
                json={"phone_number": "9876543214"},
            )

    assert resp.status_code == 200
    body = resp.get_json()
    assert body["success"] is True
    assert body["data"]["expires_in_seconds"] == 300
    assert body["data"]["resend_cooldown_seconds"] == 60
    assert len(captured) == 1

    sent_recipient = captured[0]["payload"]["recipients"][0]
    assert sent_recipient["mobiles"] == "919876543214"
    otp_code = sent_recipient["otp"]
    assert len(otp_code) == 6 and otp_code.isdigit()

    # OTP must never be present in response body or application logs
    assert otp_code not in json.dumps(body)
    assert otp_code not in caplog.text

    record = PasswordResetOTP.query.one()
    assert record.otp_hash != otp_code
    assert len(record.otp_hash) == 64


def test_resend_cooldown_and_otp_invalidation_on_resend(client, monkeypatch):
    _register_user(client, phone="9876543215", email="cooldown@journex.org")
    _configure_msg91(monkeypatch)
    captured = []

    with patch("urllib.request.urlopen", side_effect=_mock_msg91_success(captured)):
        resp1 = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543215"},
        )
        assert resp1.status_code == 200

        # Immediate second request blocked by cooldown
        resp2 = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543215"},
        )
        assert resp2.status_code == 429
        assert "wait" in resp2.get_json()["message"].lower()

        # Simulate cooldown elapsed
        first_record = PasswordResetOTP.query.order_by(PasswordResetOTP.id.asc()).first()
        first_record.last_sent_at = datetime.now(timezone.utc) - timedelta(seconds=65)
        db.session.commit()

        resp3 = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543215"},
        )
        assert resp3.status_code == 200

    db.session.refresh(first_record)
    assert first_record.invalidated_at is not None

    # Old OTP cannot be verified after new OTP was issued
    old_otp = captured[0]["payload"]["recipients"][0]["otp"]
    new_otp = captured[1]["payload"]["recipients"][0]["otp"]
    verify_old = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543215", "otp": old_otp},
    )
    assert verify_old.status_code == 400

    verify_new = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543215", "otp": new_otp},
    )
    assert verify_new.status_code == 200


def test_verify_otp_expiry_after_5_minutes(client, monkeypatch):
    _register_user(client, phone="9876543216", email="expiry@journex.org")
    _configure_msg91(monkeypatch)
    captured = []

    with patch("urllib.request.urlopen", side_effect=_mock_msg91_success(captured)):
        resp = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543216"},
        )
        assert resp.status_code == 200

    record = PasswordResetOTP.query.one()
    record.expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    db.session.commit()

    otp_code = captured[0]["payload"]["recipients"][0]["otp"]
    verify_resp = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543216", "otp": otp_code},
    )
    assert verify_resp.status_code == 400
    assert "expired" in verify_resp.get_json()["message"].lower()


def test_verify_otp_attempt_limits(client, monkeypatch):
    _register_user(client, phone="9876543217", email="attempts@journex.org")
    _configure_msg91(monkeypatch)
    captured = []

    with patch("urllib.request.urlopen", side_effect=_mock_msg91_success(captured)):
        resp = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543217"},
        )
        assert resp.status_code == 200

    real_otp = captured[0]["payload"]["recipients"][0]["otp"]
    wrong_otp = "000000" if real_otp != "000000" else "999999"

    for attempt in range(4):
        bad_resp = client.post(
            "/api/v1/auth/forgot-password/verify-otp",
            json={"phone_number": "9876543217", "otp": wrong_otp},
        )
        assert bad_resp.status_code == 400
        assert "remaining" in bad_resp.get_json()["message"].lower()

    # 5th failed attempt locks out the OTP
    fifth_resp = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543217", "otp": wrong_otp},
    )
    assert fifth_resp.status_code == 429
    assert "maximum" in fifth_resp.get_json()["message"].lower()

    # Even submitting the real OTP afterwards fails because record was invalidated
    after_lock = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543217", "otp": real_otp},
    )
    assert after_lock.status_code == 400


def test_full_password_reset_updates_scrypt_hash_invalidates_otp_and_revokes_tokens(client, monkeypatch):
    reg_data = _register_user(
        client,
        phone="9876543218",
        email="fullreset@journex.org",
        password="OldPassword@123",
    )
    old_access_token = reg_data["tokens"]["access_token"]
    old_refresh_token = reg_data["tokens"]["refresh_token"]

    # Confirm pre-reset token currently works
    me_before = client.get(
        "/api/v1/auth/me",
        headers={"Authorization": f"Bearer {old_access_token}"},
    )
    assert me_before.status_code == 200

    _configure_msg91(monkeypatch)
    captured = []
    with patch("urllib.request.urlopen", side_effect=_mock_msg91_success(captured)):
        otp_req = client.post(
            "/api/v1/auth/forgot-password/request-otp",
            json={"phone_number": "9876543218", "role": "USER"},
        )
        assert otp_req.status_code == 200

    otp_code = captured[0]["payload"]["recipients"][0]["otp"]
    verify_resp = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543218", "otp": otp_code, "role": "USER"},
    )
    assert verify_resp.status_code == 200
    reset_token = verify_resp.get_json()["data"]["reset_token"]
    assert reset_token

    # Reject mismatched confirmation password
    mismatch_resp = client.post(
        "/api/v1/auth/forgot-password/reset-password",
        json={
            "phone_number": "9876543218",
            "reset_token": reset_token,
            "new_password": "NewStrong@456",
            "confirm_password": "Different@456",
            "role": "USER",
        },
    )
    assert mismatch_resp.status_code == 400

    # Reject weak password
    weak_resp = client.post(
        "/api/v1/auth/forgot-password/reset-password",
        json={
            "phone_number": "9876543218",
            "reset_token": reset_token,
            "new_password": "weak",
            "confirm_password": "weak",
            "role": "USER",
        },
    )
    assert weak_resp.status_code == 400

    # Complete reset cleanly
    reset_resp = client.post(
        "/api/v1/auth/forgot-password/reset-password",
        json={
            "phone_number": "9876543218",
            "reset_token": reset_token,
            "new_password": "NewStrong@456",
            "confirm_password": "NewStrong@456",
            "role": "USER",
        },
    )
    assert reset_resp.status_code == 200
    assert reset_resp.get_json()["data"]["password_updated"] is True

    # Verify scrypt password hash updated & OTP invalidated
    user = User.query.filter_by(phone_number="+919876543218").one()
    assert user.password_hash.startswith("scrypt:")
    assert user.check_password("NewStrong@456")
    assert not user.check_password("OldPassword@123")
    assert user.token_version == 1

    otp_row = PasswordResetOTP.query.one()
    assert otp_row.used_at is not None
    assert otp_row.invalidated_at is not None
    assert otp_row.reset_token_hash is None

    # Replay reset with same reset_token or OTP must fail
    replay_reset = client.post(
        "/api/v1/auth/forgot-password/reset-password",
        json={
            "phone_number": "9876543218",
            "reset_token": reset_token,
            "new_password": "AnotherStrong@789",
            "confirm_password": "AnotherStrong@789",
        },
    )
    assert replay_reset.status_code == 401

    replay_verify = client.post(
        "/api/v1/auth/forgot-password/verify-otp",
        json={"phone_number": "9876543218", "otp": otp_code},
    )
    assert replay_verify.status_code == 400

    # Existing access token and refresh token must both be revoked
    me_after = client.get(
        "/api/v1/auth/me",
        headers={"Authorization": f"Bearer {old_access_token}"},
    )
    assert me_after.status_code == 401

    refresh_after = client.post(
        "/api/v1/auth/refresh",
        headers={"Authorization": f"Bearer {old_refresh_token}"},
    )
    assert refresh_after.status_code == 401

    # Old password fails login, new password succeeds and issues non-revoked tokens
    old_login = client.post(
        "/api/v1/auth/login",
        json={"email": "fullreset@journex.org", "password": "OldPassword@123", "role": "USER"},
    )
    assert old_login.status_code == 401

    new_login = client.post(
        "/api/v1/auth/login",
        json={"email": "fullreset@journex.org", "password": "NewStrong@456", "role": "USER"},
    )
    assert new_login.status_code == 200
    new_access = new_login.get_json()["data"]["tokens"]["access_token"]
    me_new = client.get(
        "/api/v1/auth/me",
        headers={"Authorization": f"Bearer {new_access}"},
    )
    assert me_new.status_code == 200


def test_request_otp_endpoint_rate_limiting():
    """Verify Flask-Limiter enforces 5 requests per minute on forgot-password/request-otp."""
    from app.extensions import limiter

    app = create_app("testing")
    app.config["RATELIMIT_ENABLED"] = True
    limiter.init_app(app)
    limiter.enabled = True
    limiter.reset()

    try:
        with app.app_context():
            db.create_all()
            test_client = app.test_client()

            statuses = []
            for _ in range(6):
                resp = test_client.post(
                    "/api/v1/auth/forgot-password/request-otp",
                    json={"phone_number": "9876543219"},
                )
                statuses.append(resp.status_code)

            # First 5 reach validation/anti-enumeration check (503 unconfigured gateway); 6th is rate limited (429)
            assert statuses[:5] == [503, 503, 503, 503, 503]
            assert statuses[5] == 429

            db.session.remove()
            db.drop_all()
    finally:
        limiter.enabled = False
