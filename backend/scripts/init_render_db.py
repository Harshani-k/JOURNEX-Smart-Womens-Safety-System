"""
JOURNEX – Internal Database Bootstrap Script for Render (Testing / Demo Only)

Creates and migrates a SQLite database file inside the Render container (or
applies Alembic migrations to a configured DATABASE_URL) so you can run all
12 relational tables without provisioning a separate PostgreSQL instance.

IMPORTANT WARNING (EPHEMERAL STORAGE ON RENDER):
- On Render Free Web Services, the container filesystem is EPHEMERAL.
  Every redeploy, restart, or 15-minute idle spin-down WIPES local SQLite data
  (users, contacts, journeys, check-ins, and alerts).
- For persistent data without a separate Postgres server, attach a paid
  Render Persistent Disk (e.g. /var/data) and set:
      SQLITE_DB_PATH=/var/data/journex.db
- Do NOT use ephemeral SQLite for real women's safety or emergency monitoring.

Usage on Render (Docker Start Command override):
    python scripts/init_render_db.py --serve

Or run DB init only:
    python scripts/init_render_db.py

Environment variables:
    DATABASE_URL            Optional. If set (e.g. postgresql://... or sqlite:///...),
                            migrations run directly against it.
    ALLOW_INTERNAL_SQLITE   Must be "1" (or "true") to auto-create a local SQLite
                            file when DATABASE_URL is unset. Prevents accidental
                            ephemeral SQLite usage in real production deploys.
    SQLITE_DB_PATH          Optional path for internal SQLite DB.
                            Defaults to <backend>/instance/journex.db.
    TRAIN_ML_IF_MISSING     Defaults to "1". Trains risk_model.joblib if missing.
    GUNICORN_WORKERS        Defaults to "1" (safe for Render Free 512 MB RAM).
    GUNICORN_THREADS        Defaults to "2".
    GUNICORN_TIMEOUT        Defaults to "60".
"""
import os
import subprocess
import sys
from pathlib import Path
from sqlalchemy import create_engine, inspect

BACKEND_DIR = Path(__file__).resolve().parent.parent
EXPECTED_TABLES = {
    "users",
    "token_blocklist",
    "password_reset_otps",
    "safety_profiles",
    "trusted_contacts",
    "journeys",
    "journey_locations",
    "checkins",
    "safety_events",
    "risk_analyses",
    "emergency_events",
    "emergency_alert_dispatches",
}


def _truthy(name: str, default: str = "0") -> bool:
    return os.getenv(name, default).strip().lower() in ("1", "true", "yes")


def resolve_database_url() -> tuple[str, bool]:
    """Return (database_url, is_internal_sqlite)."""
    raw = (os.getenv("DATABASE_URL") or "").strip()
    if raw:
        if raw.startswith("postgres://"):
            raw = "postgresql+psycopg2://" + raw[len("postgres://"):]
        return raw, raw.startswith("sqlite:")

    if not _truthy("ALLOW_INTERNAL_SQLITE"):
        print(
            "[ERROR] DATABASE_URL is not set and ALLOW_INTERNAL_SQLITE is not enabled.\n"
            "        Set DATABASE_URL to your PostgreSQL URI, OR explicitly set\n"
            "        ALLOW_INTERNAL_SQLITE=1 for testing/demo SQLite inside the container.",
            file=sys.stderr,
        )
        sys.exit(1)

    default_path = BACKEND_DIR / "instance" / "journex.db"
    db_path = Path(os.getenv("SQLITE_DB_PATH", str(default_path))).expanduser().resolve()
    db_path.parent.mkdir(parents=True, exist_ok=True)

    # SQLAlchemy absolute SQLite URL format (3 slashes + absolute path)
    posix_path = db_path.as_posix()
    sqlite_url = f"sqlite:////{posix_path.lstrip('/')}" if posix_path.startswith("/") else f"sqlite:///{posix_path}"

    print("=" * 72)
    print("[WARNING] Using INTERNAL SQLite database inside the server container:")
    print(f"          {db_path}")
    print("          On Render Free tier, local disk is EPHEMERAL and resets on")
    print("          restarts/redeploys/spin-down. TESTING / DEMO ONLY.")
    print("          Mount a Render Persistent Disk and set SQLITE_DB_PATH to keep data.")
    print("=" * 72)
    return sqlite_url, True


def ensure_ml_model() -> None:
    model_path = BACKEND_DIR / "app" / "ml" / "models" / "risk_model.joblib"
    if model_path.exists():
        print(f"[OK] ML model artifact present: {model_path.name}")
        return
    if not _truthy("TRAIN_ML_IF_MISSING", default="1"):
        print(f"[WARN] ML model missing at {model_path} (TRAIN_ML_IF_MISSING=0).")
        return
    print("[INFO] ML model missing — training Random Forest model...")
    subprocess.run([sys.executable, "-m", "app.ml.train"], cwd=str(BACKEND_DIR), check=True)
    print("[OK] ML model training complete.")


def run_migrations(database_url: str, is_sqlite: bool) -> None:
    env = os.environ.copy()
    env["DATABASE_URL"] = database_url
    env.setdefault("FLASK_APP", "wsgi:application")

    # For migration CLI only, avoid failing if caller has not finished setting runtime CORS/Redis
    # while running a standalone DB bootstrap check. Real gunicorn start still enforces ProductionConfig.
    if _truthy("DB_INIT_STANDALONE"):
        env.setdefault("FLASK_ENV", "development")

    print("[INFO] Applying Alembic database migrations (flask db upgrade)...")
    result = subprocess.run(
        [sys.executable, "-m", "flask", "db", "upgrade"],
        cwd=str(BACKEND_DIR),
        env=env,
        text=True,
    )
    if result.returncode != 0:
        raise RuntimeError(f"flask db upgrade failed with exit code {result.returncode}")

    # Verify all 12 relational tables exist
    engine = create_engine(database_url)
    try:
        tables = set(inspect(engine).get_table_names())
    finally:
        engine.dispose()

    missing = sorted(EXPECTED_TABLES - tables)
    if missing:
        raise RuntimeError(f"Migration finished, but expected tables are missing: {missing}")

    extra_info = f" (SQLite file ready)" if is_sqlite else " (external DB ready)"
    print(f"[OK] Verified all {len(EXPECTED_TABLES)}/{len(EXPECTED_TABLES)} JOURNEX tables{extra_info}.")


def main() -> None:
    serve = "--serve" in sys.argv[1:]
    database_url, is_sqlite = resolve_database_url()
    os.environ["DATABASE_URL"] = database_url
    ensure_ml_model()
    run_migrations(database_url, is_sqlite)
    print("[DONE] Database initialization succeeded.")

    if serve:
        port = os.getenv("PORT", "5000")
        workers = os.getenv("GUNICORN_WORKERS", "1")
        threads = os.getenv("GUNICORN_THREADS", "2")
        timeout = os.getenv("GUNICORN_TIMEOUT", "60")
        cmd = [
            "gunicorn",
            "--bind", f"0.0.0.0:{port}",
            "--workers", workers,
            "--threads", threads,
            "--timeout", timeout,
            "--access-logfile", "-",
            "--error-logfile", "-",
            "wsgi:application",
        ]
        print(f"[INFO] Starting Gunicorn: {' '.join(cmd)}")
        os.chdir(str(BACKEND_DIR))
        os.execvp("gunicorn", cmd)


if __name__ == "__main__":
    main()
