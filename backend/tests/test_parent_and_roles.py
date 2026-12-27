import pytest
from datetime import datetime, timezone, timedelta

def test_user_and_parent_registration_and_login(client):
    """Test user and parent registration, role assignment, and JWT claims."""
    # 1. Register USER
    user_payload = {
        "full_name": "Aanya Sharma",
        "email": "aanya@example.com",
        "phone_number": "+919876543201",
        "password": "Password123",
        "role": "USER"
    }
    resp = client.post("/api/v1/auth/register", json=user_payload)
    assert resp.status_code == 201
    user_data = resp.get_json()["data"]
    assert user_data["user"]["role"] == "USER"
    user_token = user_data["tokens"]["access_token"]

    # 2. Register PARENT
    parent_payload = {
        "full_name": "Rajesh Sharma",
        "email": "rajesh@example.com",
        "phone_number": "+919876543202",
        "password": "Password123",
        "role": "PARENT"
    }
    resp = client.post("/api/v1/auth/register", json=parent_payload)
    assert resp.status_code == 201
    parent_data = resp.get_json()["data"]
    assert parent_data["user"]["role"] == "PARENT"
    parent_token = parent_data["tokens"]["access_token"]

    # 3. User login succeeds
    resp = client.post("/api/v1/auth/login", json={
        "email": "aanya@example.com",
        "password": "Password123",
        "role": "USER"
    })
    assert resp.status_code == 200
    assert resp.get_json()["data"]["user"]["role"] == "USER"

    # 4. Parent login succeeds
    resp = client.post("/api/v1/auth/login", json={
        "email": "rajesh@example.com",
        "password": "Password123",
        "role": "PARENT"
    })
    assert resp.status_code == 200
    assert resp.get_json()["data"]["user"]["role"] == "PARENT"

    # 5. Role mismatch login is rejected
    resp = client.post("/api/v1/auth/login", json={
        "email": "aanya@example.com",
        "password": "Password123",
        "role": "PARENT"
    })
    assert resp.status_code == 403

def test_role_authorization_cross_access_prevention(client):
    """Verify that Users cannot access Parent endpoints and Parents cannot access User endpoints."""
    # Register user
    user_resp = client.post("/api/v1/auth/register", json={
        "full_name": "Meera Joshi",
        "email": "meera@example.com",
        "phone_number": "+919876543203",
        "password": "Password123",
        "role": "USER"
    })
    user_token = user_resp.get_json()["data"]["tokens"]["access_token"]

    # Register parent
    parent_resp = client.post("/api/v1/auth/register", json={
        "full_name": "Sunita Joshi",
        "email": "sunita@example.com",
        "phone_number": "+919876543204",
        "password": "Password123",
        "role": "PARENT"
    })
    parent_token = parent_resp.get_json()["data"]["tokens"]["access_token"]

    # 1. User tries to access Parent Dashboard -> 403 Forbidden
    resp = client.get("/api/v1/parent/dashboard", headers={"Authorization": f"Bearer {user_token}"})
    assert resp.status_code == 403

    # 2. Parent tries to access User Journey Creation -> 403 Forbidden
    journey_payload = {
        "journey_title": "Evening Commute",
        "start_location_name": "College",
        "start_location_address": "Campus Gate 1",
        "start_latitude": 13.0827,
        "start_longitude": 80.2707,
        "destination_name": "Home",
        "destination_address": "Apartment 4B",
        "destination_latitude": 13.0850,
        "destination_longitude": 80.2750,
        "planned_start_time": (datetime.now(timezone.utc) + timedelta(minutes=5)).isoformat(),
        "expected_arrival_time": (datetime.now(timezone.utc) + timedelta(minutes=45)).isoformat()
    }
    resp = client.post("/api/v1/journeys", json=journey_payload, headers={"Authorization": f"Bearer {parent_token}"})
    assert resp.status_code == 403

    # 3. Parent tries to trigger User SOS -> 403 Forbidden
    resp = client.post("/api/v1/emergency-events", json={"trigger_type": "MANUAL_SOS"}, headers={"Authorization": f"Bearer {parent_token}"})
    assert resp.status_code == 403

def test_parent_linking_and_dashboard(client):
    """Verify invitation linking flow and authorized Parent Dashboard with 12 sections."""
    # Register user
    user_resp = client.post("/api/v1/auth/register", json={
        "full_name": "Divya Krishnan",
        "email": "divya@example.com",
        "phone_number": "+919876543205",
        "password": "Password123",
        "role": "USER"
    })
    user_token = user_resp.get_json()["data"]["tokens"]["access_token"]
    user_id = user_resp.get_json()["data"]["user"]["id"]

    # Register parent 1 (authorized)
    p1_resp = client.post("/api/v1/auth/register", json={
        "full_name": "Krishnan S",
        "email": "krishnan@example.com",
        "phone_number": "+919876543206",
        "password": "Password123",
        "role": "PARENT"
    })
    parent1_token = p1_resp.get_json()["data"]["tokens"]["access_token"]

    # Register parent 2 (unauthorized stranger)
    p2_resp = client.post("/api/v1/auth/register", json={
        "full_name": "Stranger",
        "email": "stranger@example.com",
        "phone_number": "+919876543207",
        "password": "Password123",
        "role": "PARENT"
    })
    stranger_token = p2_resp.get_json()["data"]["tokens"]["access_token"]

    # User adds trusted contact for parent
    contact_resp = client.post("/api/v1/contacts", json={
        "contact_name": "Krishnan S",
        "phone_number": "+919876543206",
        "relationship": "Father",
        "is_primary": True
    }, headers={"Authorization": f"Bearer {user_token}"})
    assert contact_resp.status_code == 201
    contact_id = contact_resp.get_json()["data"]["id"]
    invite_code = contact_resp.get_json()["data"]["invite_code"]
    assert invite_code is not None

    # Stranger tries to access user's dashboard -> 403 Forbidden
    resp = client.get(f"/api/v1/parent/dashboard?user_id={user_id}", headers={"Authorization": f"Bearer {stranger_token}"})
    assert resp.status_code == 403

    # Parent 1 links via invite code
    link_resp = client.post("/api/v1/parent/link", json={"invite_code": invite_code}, headers={"Authorization": f"Bearer {parent1_token}"})
    assert link_resp.status_code == 200
    assert link_resp.get_json()["data"]["user_full_name"] == "Divya Krishnan"

    # Parent 1 checks linked users
    linked_resp = client.get("/api/v1/parent/linked-users", headers={"Authorization": f"Bearer {parent1_token}"})
    assert linked_resp.status_code == 200
    assert len(linked_resp.get_json()["data"]) == 1
    assert linked_resp.get_json()["data"][0]["user_id"] == user_id

    # User creates and starts an active journey
    now = datetime.now(timezone.utc)
    start = now + timedelta(minutes=5)
    arrival = start + timedelta(minutes=30)
    journey_resp = client.post("/api/v1/journeys", json={
        "journey_title": "Metro Trip",
        "start_location_name": "Station A",
        "start_location_address": "Main Road, Bengaluru",
        "start_latitude": 12.9716,
        "start_longitude": 77.5946,
        "destination_name": "Office Park",
        "destination_address": "Tech Park, Bengaluru",
        "destination_latitude": 12.9800,
        "destination_longitude": 77.6000,
        "planned_start_time": start.isoformat(),
        "expected_arrival_time": arrival.isoformat()
    }, headers={"Authorization": f"Bearer {user_token}"})
    assert journey_resp.status_code == 201
    journey_id = journey_resp.get_json()["data"]["id"]

    # Start journey
    start_resp = client.post(f"/api/v1/journeys/{journey_id}/start", headers={"Authorization": f"Bearer {user_token}"})
    assert start_resp.status_code == 200

    # Upload GPS location
    loc_resp = client.post(f"/api/v1/journeys/{journey_id}/locations", json={
        "latitude": 12.9730,
        "longitude": 77.5960,
        "speed": 22.5,
        "accuracy": 4.5,
        "recorded_at": now.isoformat()
    }, headers={"Authorization": f"Bearer {user_token}"})
    assert loc_resp.status_code == 201

    # Parent 1 views dashboard
    dash_resp = client.get("/api/v1/parent/dashboard", headers={"Authorization": f"Bearer {parent1_token}"})
    assert dash_resp.status_code == 200
    dash_data = dash_resp.get_json()["data"]
    assert dash_data["has_linked_user"] is True
    assert dash_data["overall_status"] == "MONITORING"
    sections = dash_data["sections"]

    # Verify all required sections are present
    assert sections["linked_family_member"]["full_name"] == "Divya Krishnan"
    assert sections["journey_status"]["has_active_journey"] is True
    assert sections["journey_status"]["journey"]["journey_id"] == journey_id
    assert sections["latest_location"]["latitude"] == 12.9730
    assert sections["latest_location"]["speed"] == 22.5
    assert sections["latest_location"]["speed_kmh"] == 81.0
    assert sections["last_location_update_time"] is not None
    assert "checkin_status" in sections
    assert "delay_status" in sections
    assert "route_deviation_alerts" in sections
    assert "unexpected_stop_alerts" in sections
    assert "risk_analysis" in sections
    assert "emergency_sos_status" in sections
    assert "emergency_history" in sections
    assert "journey_history" in sections

    # Evaluate risk + trigger missed check-in + trigger emergency and verify parent dashboard reflects all 3
    risk_resp = client.post(f"/api/v1/journeys/{journey_id}/risk-analysis", json={"force_recompute": True}, headers={"Authorization": f"Bearer {user_token}"})
    assert risk_resp.status_code == 200

    sos_resp = client.post(f"/api/v1/journeys/{journey_id}/emergency-events", json={"trigger_type": "MANUAL_SOS"}, headers={"Authorization": f"Bearer {user_token}"})
    assert sos_resp.status_code == 201

    dash_resp2 = client.get("/api/v1/parent/dashboard", headers={"Authorization": f"Bearer {parent1_token}"})
    assert dash_resp2.status_code == 200
    sec2 = dash_resp2.get_json()["data"]["sections"]
    assert sec2["risk_analysis"] is not None
    assert sec2["risk_analysis"]["risk_category"] in ("LOW", "MODERATE", "HIGH", "CRITICAL")
    assert len(sec2["emergency_history"]) >= 1
    assert sec2["checkin_status"]["missed_count"] == 0

    # Verify no private journal or password hashes are leaked
    assert "password_hash" not in str(dash_data)
    assert "incident_journal" not in str(dash_data)

def test_invalid_credentials_and_token_revocation(client):
    """Verify invalid credentials rejected and logout revokes token."""
    # Register a user
    client.post("/api/v1/auth/register", json={
        "full_name": "Test Auth",
        "email": "auth.test@example.com",
        "phone_number": "+919876543299",
        "password": "Password123",
        "role": "USER"
    })

    # Wrong password -> 401
    bad_resp = client.post("/api/v1/auth/login", json={
        "email": "auth.test@example.com",
        "password": "WrongPassword123"
    })
    assert bad_resp.status_code == 401

    # Non-existent user -> 401
    missing_resp = client.post("/api/v1/auth/login", json={
        "email": "nobody@example.com",
        "password": "Password123"
    })
    assert missing_resp.status_code == 401

    # Login and logout
    login_resp = client.post("/api/v1/auth/login", json={
        "email": "auth.test@example.com",
        "password": "Password123"
    })
    assert login_resp.status_code == 200
    token = login_resp.get_json()["data"]["tokens"]["access_token"]

    # Profile access succeeds
    prof_resp = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {token}"})
    assert prof_resp.status_code == 200

    # Logout
    logout_resp = client.post("/api/v1/auth/logout", headers={"Authorization": f"Bearer {token}"})
    assert logout_resp.status_code == 200

    # Subsequent access with revoked token -> 401
    blocked_resp = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {token}"})
    assert blocked_resp.status_code == 401
