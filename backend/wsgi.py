"""
JOURNEX – Production WSGI Entry Point
Phase 11: Production Deployment & Standalone Readiness

Entry point for production WSGI application servers (Gunicorn, Waitress, uWSGI)
running behind an Nginx reverse proxy with TLS termination.
"""
import os
from dotenv import load_dotenv

# Load production environment variables
load_dotenv()

from werkzeug.middleware.proxy_fix import ProxyFix
from app import create_app

# Default to production environment
env = os.getenv("FLASK_ENV", "production")
application = create_app(env)

# Respect X-Forwarded-For / X-Forwarded-Proto when running behind an HTTPS reverse proxy
if os.getenv("ENABLE_PROXY_FIX", "1").strip().lower() in ("1", "true", "yes"):
    application.wsgi_app = ProxyFix(application.wsgi_app, x_for=1, x_proto=1, x_host=1)

if __name__ == "__main__":
    port = int(os.getenv("PORT", 5000))
    application.run(host="0.0.0.0", port=port)
