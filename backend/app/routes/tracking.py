"""
JOURNEX – Public Live Web Tracking Link (Zero-Cost Leaflet + OpenStreetMap)
Generates signed, time-limited tokens so guardians without the Android app
can track an active journey in any mobile browser.
"""

from flask import Blueprint, current_app, render_template_string
from flask_jwt_extended import get_jwt_identity
from itsdangerous import URLSafeTimedSerializer, BadSignature, SignatureExpired
from app.utils.decorators import role_required
from app.utils.response import api_response
from app.utils.exceptions import NotFoundException, ForbiddenException, BadRequestException
from app.models.journey import Journey
from app.models.journey_location import JourneyLocation
from app.models.emergency_event import EmergencyEvent

tracking_bp = Blueprint("tracking", __name__)

TRACK_TOKEN_SALT = "journex-live-track-v1"
TRACK_TOKEN_MAX_AGE_SECONDS = 86400  # 24 hours


def generate_tracking_token(journey_id: int, user_id: int) -> str:
    serializer = URLSafeTimedSerializer(current_app.config["SECRET_KEY"])
    return serializer.dumps({"jid": journey_id, "uid": user_id}, salt=TRACK_TOKEN_SALT)


def verify_tracking_token(token: str) -> dict:
    serializer = URLSafeTimedSerializer(current_app.config["SECRET_KEY"])
    try:
        return serializer.loads(token, salt=TRACK_TOKEN_SALT, max_age=TRACK_TOKEN_MAX_AGE_SECONDS)
    except SignatureExpired:
        raise BadRequestException("Tracking link has expired.")
    except BadSignature:
        raise BadRequestException("Invalid tracking link.")


@tracking_bp.route("/api/v1/journeys/<int:journey_id>/share-link", methods=["GET"])
@role_required("USER")
def create_share_link(journey_id: int):
    """Generate a signed, time-limited live tracking URL for an active journey."""
    user_id = int(get_jwt_identity())
    journey = Journey.query.filter_by(id=journey_id).first()
    if not journey:
        raise NotFoundException("Journey not found.")
    if journey.user_id != user_id:
        raise ForbiddenException("You do not have permission to share this journey.")

    token = generate_tracking_token(journey.id, user_id)
    return api_response(
        data={
            "journey_id": journey.id,
            "token": token,
            "track_path": f"/track/{token}",
            "expires_in_seconds": TRACK_TOKEN_MAX_AGE_SECONDS,
            "expires_in_hours": 24,
        },
        message="Live tracking link generated.",
        status_code=200,
        success=True,
    )


@tracking_bp.route("/api/v1/public/track/<token>", methods=["GET"])
def public_track_data(token: str):
    """Public read-only telemetry endpoint gated by signed time-limited token."""
    payload = verify_tracking_token(token)
    journey = Journey.query.filter_by(id=payload.get("jid"), user_id=payload.get("uid")).first()
    if not journey:
        raise NotFoundException("Journey not found.")

    latest_loc = (
        JourneyLocation.query.filter_by(journey_id=journey.id)
        .order_by(JourneyLocation.recorded_at.desc(), JourneyLocation.id.desc())
        .first()
    )
    active_sos = EmergencyEvent.query.filter_by(journey_id=journey.id, status="ACTIVE").first()

    return api_response(
        data={
            "journey_title": journey.journey_title,
            "destination": journey.destination_name,
            "status": journey.status,
            "is_sos_active": active_sos is not None,
            "sos_level": active_sos.current_escalation_level if active_sos else 0,
            "location": {
                "latitude": latest_loc.latitude,
                "longitude": latest_loc.longitude,
                "speed_kmh": round(latest_loc.speed * 3.6, 1) if latest_loc.speed is not None else 0.0,
                "accuracy": latest_loc.accuracy,
                "recorded_at": latest_loc.recorded_at.isoformat() if latest_loc.recorded_at else None,
            }
            if latest_loc
            else None,
        },
        message="Live tracking telemetry retrieved.",
        status_code=200,
        success=True,
    )


_LEAFLET_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>JOURNEX Live Safety Tracker</title>
  <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
  <style>
    body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #f8f7fc; color: #1d1b20; }
    .header { background: #5e35b1; color: #fff; padding: 12px 16px; display: flex; justify-content: space-between; align-items: center; }
    .sos-banner { background: #d32f2f; color: #fff; padding: 10px 16px; font-weight: 700; display: none; }
    .info { padding: 10px 16px; background: #fff; border-bottom: 1px solid #e6e1f0; font-size: 14px; }
    #map { height: calc(100vh - 115px); width: 100%; }
  </style>
</head>
<body>
  <div class="header">
    <strong>JOURNEX Live Safety Tracker</strong>
    <span id="status">Loading...</span>
  </div>
  <div id="sosBanner" class="sos-banner">SOS ALERT ACTIVE — Escalation Level <span id="sosLevel">1</span></div>
  <div class="info">
    <div><strong>Destination:</strong> <span id="dest">--</span></div>
    <div><strong>Last Update:</strong> <span id="updated">Waiting for GPS...</span> | <strong>Speed:</strong> <span id="speed">0</span> km/h</div>
  </div>
  <div id="map"></div>
  <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
  <script>
    const map = L.map('map').setView([11.0168, 76.9558], 13);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors'
    }).addTo(map);
    let marker = null;
    async function refresh() {
      try {
        const res = await fetch('/api/v1/public/track/{{ token }}');
        const json = await res.json();
        if (!json.success) return;
        const d = json.data;
        document.getElementById('status').textContent = d.status;
        document.getElementById('dest').textContent = d.destination || '--';
        const sosEl = document.getElementById('sosBanner');
        if (d.is_sos_active) {
          sosEl.style.display = 'block';
          document.getElementById('sosLevel').textContent = d.sos_level;
        } else {
          sosEl.style.display = 'none';
        }
        if (d.location) {
          const { latitude, longitude, speed_kmh, recorded_at } = d.location;
          document.getElementById('speed').textContent = speed_kmh;
          document.getElementById('updated').textContent = recorded_at || 'Just now';
          if (!marker) {
            marker = L.marker([latitude, longitude]).addTo(map);
            map.setView([latitude, longitude], 15);
          } else {
            marker.setLatLng([latitude, longitude]);
          }
        }
      } catch (e) {}
    }
    refresh();
    setInterval(refresh, 10000);
  </script>
</body>
</html>"""


@tracking_bp.route("/track/<token>", methods=["GET"])
def public_track_page(token: str):
    """Render zero-cost Leaflet + OpenStreetMap live tracking page."""
    verify_tracking_token(token)
    return render_template_string(_LEAFLET_HTML, token=token)
