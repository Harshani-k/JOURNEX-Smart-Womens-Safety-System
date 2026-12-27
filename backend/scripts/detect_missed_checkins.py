"""Run from a production scheduler once per minute to process missed check-ins."""
import os
from dotenv import load_dotenv
from app import create_app
from app.services.checkin_service import CheckinService

load_dotenv()
app = create_app(os.getenv("FLASK_ENV", "production"))

with app.app_context():
    processed = CheckinService.detect_missed_checkins()
    print(f"Missed check-ins processed: {processed}")
