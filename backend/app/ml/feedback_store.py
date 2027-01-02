"""
JOURNEX – ML Outcome Feedback Store
Records real-world or demo emergency outcomes (CONFIRMED_EMERGENCY vs FALSE_ALARM)
alongside extracted journey telemetry features for future model recalibration.
"""

import json
import os
from datetime import datetime, timezone
from flask import current_app
from app.models.emergency_event import EmergencyEvent
from app.models.journey import Journey
from app.ml.predictor import RiskPredictor

VALID_OUTCOMES = ("CONFIRMED_EMERGENCY", "FALSE_ALARM")


def record_emergency_feedback(event: EmergencyEvent, outcome: str, notes: str | None = None) -> dict:
    """Append labeled telemetry sample to instance/ml_feedback.jsonl."""
    features = {}
    if event.journey_id:
        journey = Journey.query.filter_by(id=event.journey_id).first()
        if journey:
            predictor = RiskPredictor()
            features, _ = predictor.extract_features(journey)

    record = {
        "emergency_event_id": event.id,
        "journey_id": event.journey_id,
        "trigger_type": event.trigger_type,
        "outcome": outcome,
        "notes": notes or "",
        "features": features,
        "recorded_at": datetime.now(timezone.utc).isoformat(),
    }

    feedback_path = os.path.join(current_app.instance_path, "ml_feedback.jsonl")
    os.makedirs(current_app.instance_path, exist_ok=True)
    with open(feedback_path, "a", encoding="utf-8") as f:
        f.write(json.dumps(record) + "\n")

    return record
