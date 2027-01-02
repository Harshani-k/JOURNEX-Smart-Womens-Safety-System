"""
JOURNEX – Lightweight In-Process Background Safety Scheduler
Runs periodic auto-escalation for unacknowledged ACTIVE emergencies without requiring
an external paid Celery/Redis worker process.
"""

import logging
import threading
from flask import Flask

logger = logging.getLogger(__name__)


def start_background_safety_scheduler(app: Flask, interval_seconds: int = 60) -> None:
    """Start a daemon thread for periodic emergency auto-escalation (skipped during tests)."""
    if app.config.get("TESTING") or app.extensions.get("journex_safety_scheduler_started"):
        return

    app.extensions["journex_safety_scheduler_started"] = True
    stop_event = threading.Event()
    app.extensions["journex_safety_scheduler_stop"] = stop_event

    def _run_loop():
        while not stop_event.wait(interval_seconds):
            try:
                with app.app_context():
                    from app.services.emergency_service import EmergencyService
                    escalated = EmergencyService.auto_escalate_overdue_events()
                    if escalated > 0:
                        logger.info("[SafetyScheduler] Auto-escalated %d overdue emergency event(s).", escalated)
            except Exception as exc:
                logger.warning("[SafetyScheduler] Periodic sweep failed: %s", exc)

    worker = threading.Thread(target=_run_loop, name="journex-safety-scheduler", daemon=True)
    worker.start()
    logger.info("[SafetyScheduler] Started in-process safety escalation thread (%ds interval).", interval_seconds)
