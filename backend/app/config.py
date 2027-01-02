import os
from datetime import timedelta
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent


def _parse_cors_origins(raw: str | None) -> list[str]:
    if not raw:
        return []
    return [origin.strip() for origin in raw.split(",") if origin.strip()]


def _normalize_database_url(raw: str | None) -> str | None:
    """Normalizes postgres:// and postgresql:// URIs to postgresql+psycopg2:// for SQLAlchemy 2.x."""
    if not raw:
        return raw
    url = raw.strip()
    if url.startswith("postgres://"):
        return "postgresql+psycopg2://" + url[len("postgres://"):]
    if url.startswith("postgresql://"):
        return "postgresql+psycopg2://" + url[len("postgresql://"):]
    return url


class BaseConfig:
    PROJECT_NAME = "JOURNEX - Smart Women's Safety Check-In and Journey Monitoring System"
    API_VERSION = "v1"
    SECRET_KEY = os.getenv("SECRET_KEY", "journex-dev-secret-key-change-in-prod")

    # JWT Configuration
    JWT_SECRET_KEY = os.getenv("JWT_SECRET_KEY", "journex-jwt-dev-secret-change-in-prod")
    JWT_ACCESS_TOKEN_EXPIRES = timedelta(hours=int(os.getenv("JWT_ACCESS_TOKEN_HOURS", 1)))
    JWT_REFRESH_TOKEN_EXPIRES = timedelta(days=int(os.getenv("JWT_REFRESH_TOKEN_DAYS", 30)))
    JWT_BLACKLIST_ENABLED = True
    JWT_BLACKLIST_TOKEN_CHECKS = ["access", "refresh"]

    # Explicit timezone for local time-of-day safety analytics (e.g. night-journey detection)
    APP_TIMEZONE = os.getenv("APP_TIMEZONE", "Asia/Kolkata")

    # Rate Limiting Configuration (override with Redis in production)
    RATELIMIT_DEFAULT = "100 per minute"
    RATELIMIT_STORAGE_URI = os.getenv("RATELIMIT_STORAGE_URI", "memory://")
    RATELIMIT_STRATEGY = "fixed-window"

    SQLALCHEMY_TRACK_MODIFICATIONS = False
    # Never default to wildcard "*" CORS
    CORS_ORIGINS = _parse_cors_origins(os.getenv("CORS_ORIGINS"))
    LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO")


class DevelopmentConfig(BaseConfig):
    DEBUG = True
    TESTING = False
    # Defaults to SQLite in instance/journex.db unless overridden by DATABASE_URL
    SQLALCHEMY_DATABASE_URI = _normalize_database_url(os.getenv("DATABASE_URL")) or (
        f"sqlite:///{BASE_DIR / 'instance' / 'journex.db'}"
    )
    CORS_ORIGINS = _parse_cors_origins(os.getenv("CORS_ORIGINS")) or [
        "http://localhost:3000",
        "http://127.0.0.1:5000",
        "http://10.0.2.2:5000",
    ]


class TestingConfig(BaseConfig):
    DEBUG = True
    TESTING = True
    SQLALCHEMY_DATABASE_URI = "sqlite:///:memory:"
    JWT_SECRET_KEY = "test-jwt-secret-key-for-journex-testing"
    JWT_ACCESS_TOKEN_EXPIRES = timedelta(minutes=15)
    JWT_REFRESH_TOKEN_EXPIRES = timedelta(days=1)
    RATELIMIT_ENABLED = False
    RATELIMIT_STORAGE_URI = "memory://"
    CORS_ORIGINS = ["http://localhost:3000"]


class ProductionConfig(BaseConfig):
    DEBUG = False
    TESTING = False
    # In production, DATABASE_URL, CORS_ORIGINS, RATELIMIT_STORAGE_URI (Redis),
    # SECRET_KEY, and JWT_SECRET_KEY must be explicitly provided via environment variables.
    SQLALCHEMY_DATABASE_URI = _normalize_database_url(os.getenv("DATABASE_URL"))
    CORS_ORIGINS = _parse_cors_origins(os.getenv("CORS_ORIGINS"))
    RATELIMIT_DEFAULT = os.getenv("RATELIMIT_DEFAULT", "60 per minute")
    RATELIMIT_STORAGE_URI = os.getenv("RATELIMIT_STORAGE_URI", "")
    SESSION_COOKIE_SECURE = True
    SESSION_COOKIE_HTTPONLY = True
    REMEMBER_COOKIE_SECURE = True
    REMEMBER_COOKIE_HTTPONLY = True


config_by_name = {
    "development": DevelopmentConfig,
    "testing": TestingConfig,
    "production": ProductionConfig,
    "default": DevelopmentConfig
}
