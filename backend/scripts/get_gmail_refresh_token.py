"""
One-time helper to obtain GMAIL_REFRESH_TOKEN using your Google OAuth2 Client ID & Secret.
Usage:
  $env:GMAIL_CLIENT_ID="..."
  $env:GMAIL_CLIENT_SECRET="..."
  backend\\.venv\\Scripts\\python.exe backend\\scripts\\get_gmail_refresh_token.py
"""

import json
import os
import urllib.parse
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, HTTPServer

SCOPES = "https://www.googleapis.com/auth/gmail.send"
REDIRECT_URI = "http://localhost:8765/callback"


def main():
    client_id = os.getenv("GMAIL_CLIENT_ID", "").strip() or input("Enter GMAIL_CLIENT_ID: ").strip()
    client_secret = os.getenv("GMAIL_CLIENT_SECRET", "").strip() or input("Enter GMAIL_CLIENT_SECRET: ").strip()

    auth_url = (
        "https://accounts.google.com/o/oauth2/v2/auth?"
        + urllib.parse.urlencode({
            "client_id": client_id,
            "redirect_uri": REDIRECT_URI,
            "response_type": "code",
            "scope": SCOPES,
            "access_type": "offline",
            "prompt": "consent",
        })
    )

    code_holder = {"code": None}

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            parsed = urllib.parse.urlparse(self.path)
            qs = urllib.parse.parse_qs(parsed.query)
            code_holder["code"] = qs.get("code", [None])[0]
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b"Authorization complete! You can close this tab and return to your terminal.")

        def log_message(self, format, *args):
            pass

    print("Opening browser for Google sign-in...")
    webbrowser.open(auth_url)
    server = HTTPServer(("localhost", 8765), Handler)
    server.handle_request()

    code = code_holder["code"]
    if not code:
        print("Error: No authorization code received.")
        return

    data = urllib.parse.urlencode({
        "code": code,
        "client_id": client_id,
        "client_secret": client_secret,
        "redirect_uri": REDIRECT_URI,
        "grant_type": "authorization_code",
    }).encode("utf-8")

    req = urllib.request.Request(
        "https://oauth2.googleapis.com/token",
        data=data,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=10) as resp:
        tokens = json.loads(resp.read().decode("utf-8"))

    print("\n=== Add this to backend/.env and Render Environment Variables ===")
    print(f"GMAIL_REFRESH_TOKEN={tokens.get('refresh_token', '')}")


if __name__ == "__main__":
    main()
