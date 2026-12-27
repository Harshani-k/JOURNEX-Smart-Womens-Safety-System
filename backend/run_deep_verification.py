import time
import json
import sqlite3
import urllib.request
import urllib.error

BASE_URL = "http://127.0.0.1:5000/api/v1"
DB_PATH = "backend/instance/journex.db"
ts = int(time.time())

results = []

def record(test_id, category, description, passed, details):
    results.append({
        "id": test_id,
        "category": category,
        "description": description,
        "status": "PASS" if passed else "FAIL",
        "details": details
    })
    print(f"[{'PASS' if passed else 'FAIL'}] {test_id}: {description}")

def make_request(path, method="GET", json_data=None, headers=None):
    url = f"{BASE_URL}{path}"
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    
    data = json.dumps(json_data).encode("utf-8") if json_data else None
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req) as resp:
            body = resp.read().decode("utf-8")
            return resp.status, json.loads(body) if body else {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8")
        try:
            return e.code, json.loads(body)
        except Exception:
            return e.code, {"raw": body}
    except Exception as e:
        return 0, {"error": str(e)}

print("=== Starting Comprehensive Backend & Database Verification ===")

# 1. Register new USER account
user_email = f"verify_user_{ts}@journex.org"
user_phone = f"+91987654{str(ts)[-4:]}"
user_name = "Ananya-Rao S"
user_pass = "SecurePass123!"

status, body = make_request("/auth/register", method="POST", json_data={
    "full_name": user_name,
    "email": user_email,
    "phone_number": user_phone,
    "password": user_pass,
    "role": "USER"
})
user_reg_ok = (status == 201 and body.get("success") is True)
user_id = body.get("data", {}).get("user", {}).get("id") if user_reg_ok else None
record("AUTH-REG-01", "Authentication", "Register new USER account (with hyphen/spaces)", user_reg_ok, body)

# Inspect database record for USER
conn = sqlite3.connect(DB_PATH)
cursor = conn.cursor()
cursor.execute("SELECT id, full_name, email, phone_number, role, is_active, password_hash FROM users WHERE email = ?", (user_email,))
user_db_row = cursor.fetchone()
db_user_ok = (user_db_row is not None and user_db_row[4] == "USER" and user_db_row[5] == 1 and user_db_row[6].startswith("scrypt:"))
record("DB-USER-01", "Database", "Verify USER record persisted with scrypt hash and role", db_user_ok, {
    "row_found": user_db_row is not None,
    "id": user_db_row[0] if user_db_row else None,
    "role": user_db_row[4] if user_db_row else None,
    "is_active": user_db_row[5] if user_db_row else None,
    "hash_prefix": user_db_row[6][:16] if user_db_row else None
})

# 2. Register new PARENT account
parent_email = f"verify_parent_{ts}@journex.org"
parent_phone = f"+91987653{str(ts)[-4:]}"
parent_name = "John O'Connor"
parent_pass = "GuardianPass123!"

status, body = make_request("/auth/register", method="POST", json_data={
    "full_name": parent_name,
    "email": parent_email,
    "phone_number": parent_phone,
    "password": parent_pass,
    "role": "PARENT"
})
parent_reg_ok = (status == 201 and body.get("success") is True)
parent_id = body.get("data", {}).get("user", {}).get("id") if parent_reg_ok else None
record("AUTH-REG-02", "Authentication", "Register new PARENT account (with apostrophe)", parent_reg_ok, body)

cursor.execute("SELECT id, full_name, email, phone_number, role, is_active, password_hash FROM users WHERE email = ?", (parent_email,))
parent_db_row = cursor.fetchone()
db_parent_ok = (parent_db_row is not None and parent_db_row[4] == "PARENT" and parent_db_row[5] == 1 and parent_db_row[6].startswith("scrypt:"))
record("DB-PARENT-01", "Database", "Verify PARENT record persisted with scrypt hash and role", db_parent_ok, {
    "row_found": parent_db_row is not None,
    "id": parent_db_row[0] if parent_db_row else None,
    "role": parent_db_row[4] if parent_db_row else None,
    "is_active": parent_db_row[5] if parent_db_row else None,
    "hash_prefix": parent_db_row[6][:16] if parent_db_row else None
})

# 3. Duplicate email and mobile rejection
status, body_dup_email = make_request("/auth/register", method="POST", json_data={
    "full_name": "Another Person",
    "email": user_email,
    "phone_number": f"+91987652{str(ts)[-4:]}",
    "password": "Password123!",
    "role": "USER"
})
dup_email_ok = (status == 409 and "already exists" in body_dup_email.get("message", ""))
record("AUTH-DUP-01", "Validation", "Duplicate email rejection with 409 and friendly message", dup_email_ok, body_dup_email)

status, body_dup_phone = make_request("/auth/register", method="POST", json_data={
    "full_name": "Another Person",
    "email": f"diff_{ts}@journex.org",
    "phone_number": user_phone,
    "password": "Password123!",
    "role": "USER"
})
dup_phone_ok = (status == 409 and "phone number" in body_dup_phone.get("message", "").lower())
record("AUTH-DUP-02", "Validation", "Duplicate phone rejection with 409 and friendly message", dup_phone_ok, body_dup_phone)

# 4. Correct vs Incorrect vs Unknown credentials
status, body_correct = make_request("/auth/login", method="POST", json_data={"email": user_email, "password": user_pass, "role": "USER"})
correct_ok = (status == 200 and "access_token" in body_correct.get("data", {}).get("tokens", {}))
user_access_token = body_correct.get("data", {}).get("tokens", {}).get("access_token")
record("AUTH-LOG-01", "Authentication", "Login with correct credentials", correct_ok, {"status_code": status})

status, body_inc_pass = make_request("/auth/login", method="POST", json_data={"email": user_email, "password": "WrongPassword123!", "role": "USER"})
inc_pass_ok = (status == 401 and body_inc_pass.get("message") == "Invalid email or password. Please check your details.")
record("AUTH-LOG-02", "Authentication", "Login with incorrect password returns 401 identical message", inc_pass_ok, body_inc_pass)

status, body_unknown = make_request("/auth/login", method="POST", json_data={"email": f"ghost_{ts}@nonexistent.org", "password": "SomePassword123!", "role": "USER"})
unknown_ok = (status == 401 and body_unknown.get("message") == "Invalid email or password. Please check your details.")
record("AUTH-LOG-03", "Authentication", "Login with unknown account returns 401 identical message", unknown_ok, body_unknown)

status, body_random = make_request("/auth/login", method="POST", json_data={"email": "random!@#$%.com", "password": "xyz", "role": "USER"})
random_ok = (status in (400, 401) and body_random.get("success") is False)
record("AUTH-LOG-04", "Authentication", "Login with random/malformed credentials rejected", random_ok, body_random)

# Parent Login
status, body_parent_login = make_request("/auth/login", method="POST", json_data={"email": parent_email, "password": parent_pass, "role": "PARENT"})
parent_login_ok = (status == 200 and "access_token" in body_parent_login.get("data", {}).get("tokens", {}))
parent_access_token = body_parent_login.get("data", {}).get("tokens", {}).get("access_token")
record("AUTH-LOG-05", "Authentication", "Login as PARENT through Parent Login", parent_login_ok, {"status_code": status})

# 5. Role Mismatches
status, body_user_in_parent = make_request("/auth/login", method="POST", json_data={"email": user_email, "password": user_pass, "role": "PARENT"})
user_in_parent_ok = (status == 403 and "Role unauthorized" in body_user_in_parent.get("message", ""))
record("ROLE-MIS-01", "Role Authorization", "USER attempting Parent Login blocked with 403", user_in_parent_ok, body_user_in_parent)

status, body_parent_in_user = make_request("/auth/login", method="POST", json_data={"email": parent_email, "password": parent_pass, "role": "USER"})
parent_in_user_ok = (status == 403 and "Role unauthorized" in body_parent_in_user.get("message", ""))
record("ROLE-MIS-02", "Role Authorization", "PARENT attempting User Login blocked with 403", parent_in_user_ok, body_parent_in_user)

# 6. Cross-Calling Protected APIs with Tokens
headers_user = {"Authorization": f"Bearer {user_access_token}"}
headers_parent = {"Authorization": f"Bearer {parent_access_token}"}

# Call Parent APIs using USER token -> Expect 403 Forbidden
status, body_user_calls_parent = make_request("/parent/dashboard", headers=headers_user)
user_calls_parent_ok = (status == 403)
record("ROLE-API-01", "Role Authorization", "USER token calling /parent/dashboard returns 403 Forbidden", user_calls_parent_ok, body_user_calls_parent)

status, body_user_calls_parent2 = make_request("/parent/linked-users", headers=headers_user)
user_calls_parent2_ok = (status == 403)
record("ROLE-API-02", "Role Authorization", "USER token calling /parent/linked-users returns 403 Forbidden", user_calls_parent2_ok, body_user_calls_parent2)

# Call User-protected APIs using PARENT token -> Expect 403 Forbidden
status, body_parent_calls_journeys = make_request("/journeys", headers=headers_parent)
parent_calls_journeys_ok = (status == 403)
record("ROLE-API-03", "Role Authorization", "PARENT token calling /journeys returns 403 Forbidden", parent_calls_journeys_ok, body_parent_calls_journeys)

status, body_parent_calls_profile = make_request("/profile", headers=headers_parent)
parent_calls_profile_ok = (status == 403)
record("ROLE-API-04", "Role Authorization", "PARENT token calling /profile returns 403 Forbidden", parent_calls_profile_ok, body_parent_calls_profile)

# 7. Missing, Invalid, and Expired JWTs
status, body_no_token = make_request("/journeys")
no_token_ok = (status == 401)
record("JWT-01", "Security", "Missing JWT on protected endpoint returns 401 Unauthorized", no_token_ok, body_no_token)

status, body_invalid_token = make_request("/journeys", headers={"Authorization": "Bearer invalid.fake.token"})
invalid_token_ok = (status in (401, 422))
record("JWT-02", "Security", "Invalid/tampered JWT returns 401/422 Unprocessable/Unauthorized", invalid_token_ok, body_invalid_token)

# 8. Parent access without consent / linking
status, body_unlinked_dash = make_request("/parent/dashboard", headers=headers_parent)
unlinked_ok = (status == 200 and body_unlinked_dash.get("data", {}).get("has_linked_user") is False)
record("PARENT-CONSENT-01", "Consent & Privacy", "Parent dashboard without linked consent returns has_linked_user=False (no data leak)", unlinked_ok, {
    "has_linked_user": body_unlinked_dash.get("data", {}).get("has_linked_user"),
    "message": body_unlinked_dash.get("message")
})

# 9. Form Validation Boundaries
# Malformed email
status, body_bad_email = make_request("/auth/register", method="POST", json_data={
    "full_name": "Test Name",
    "email": "not-an-email",
    "phone_number": "+919876599999",
    "password": "Password123!",
    "role": "USER"
})
bad_email_ok = (status == 400)
record("VAL-01", "Validation", "Malformed email rejected with 400", bad_email_ok, body_bad_email)

# Invalid mobile (too short)
status, body_bad_phone = make_request("/auth/register", method="POST", json_data={
    "full_name": "Test Name",
    "email": f"test_{ts}@journex.org",
    "phone_number": "12345",
    "password": "Password123!",
    "role": "USER"
})
bad_phone_ok = (status == 400)
record("VAL-02", "Validation", "Short phone number rejected with 400", bad_phone_ok, body_bad_phone)

# Password too short
status, body_short_pass = make_request("/auth/register", method="POST", json_data={
    "full_name": "Test Name",
    "email": f"test2_{ts}@journex.org",
    "phone_number": "+919876599998",
    "password": "Short1!",
    "role": "USER"
})
short_pass_ok = (status == 400)
record("VAL-03", "Validation", "Password < 8 characters rejected with 400", short_pass_ok, body_short_pass)

# Password without digits
status, body_no_digit = make_request("/auth/register", method="POST", json_data={
    "full_name": "Test Name",
    "email": f"test3_{ts}@journex.org",
    "phone_number": "+919876599997",
    "password": "NoDigitPassword!",
    "role": "USER"
})
no_digit_ok = (status == 400)
record("VAL-04", "Validation", "Password without digits rejected with 400", no_digit_ok, body_no_digit)

# Names with hyphens, apostrophes and spaces
status, body_name_acc = make_request("/auth/register", method="POST", json_data={
    "full_name": "Mary-Jane Watson O'Connor",
    "email": f"mj_{ts}@journex.org",
    "phone_number": f"+91987651{str(ts)[-4:]}",
    "password": "ValidPassword123!",
    "role": "USER"
})
name_acc_ok = (status == 201)
record("VAL-05", "Validation", "Names with hyphens, apostrophes and spaces accepted with 201", name_acc_ok, body_name_acc)

# Save results to json
with open("backend/verification_results.json", "w") as f:
    json.dump(results, f, indent=2)

print("\n=== Summary ===")
total = len(results)
passed_cnt = sum(1 for r in results if r["status"] == "PASS")
print(f"Total Tests: {total}, Passed: {passed_cnt}, Failed: {total - passed_cnt}")
