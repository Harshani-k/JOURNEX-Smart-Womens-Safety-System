import os
import logging
from pathlib import Path
from flask import Flask
from app.config import config_by_name
from app.extensions import db, migrate, cors, jwt, limiter
from app.utils.errors import register_error_handlers
from app.utils.response import api_response
from app.models.token_blocklist import TokenBlocklist
from app.models.user import User
from app.routes.health import health_bp
from app.routes.auth import auth_bp
from app.routes.profile import profile_bp
from app.routes.contacts import contacts_bp
from app.routes.journeys import journeys_bp
from app.routes.checkins import checkins_bp
from app.routes.emergency import emergency_bp
from app.routes.parent import parent_bp
from app.routes.tracking import tracking_bp

def create_app(config_name=None):
    """
    Flask Application Factory.
    Initializes configuration, database, migrations, CORS, JWT, rate limiter,
    error handlers, and REST API blueprints.
    """
    if config_name is None:
        config_name = os.getenv("FLASK_ENV", "development")

    app = Flask(__name__, instance_relative_config=True)

    # Load configuration
    config_class = config_by_name.get(config_name, config_by_name["default"])
    app.config.from_object(config_class)
    app.config["ENV"] = config_name

    # Fail-fast production configuration guard
    if config_name == "production":
        insecure_defaults = {
            "journex-dev-secret-key-change-in-prod",
            "journex-jwt-dev-secret-change-in-prod",
            "",
        }
        if not app.config.get("SQLALCHEMY_DATABASE_URI"):
            raise RuntimeError("ProductionConfig requires DATABASE_URL environment variable.")
        if app.config.get("SECRET_KEY", "") in insecure_defaults:
            raise RuntimeError("ProductionConfig requires a non-default SECRET_KEY environment variable.")
        if app.config.get("JWT_SECRET_KEY", "") in insecure_defaults:
            raise RuntimeError("ProductionConfig requires a non-default JWT_SECRET_KEY environment variable.")
        cors_origins = app.config.get("CORS_ORIGINS") or []
        if not cors_origins or any(o.strip() == "*" for o in cors_origins):
            raise RuntimeError(
                "ProductionConfig requires explicit non-wildcard CORS_ORIGINS environment variable."
            )
        rate_uri = (app.config.get("RATELIMIT_STORAGE_URI") or "").strip().lower()
        if not rate_uri or rate_uri.startswith("memory://"):
            raise RuntimeError(
                "ProductionConfig requires a persistent shared RATELIMIT_STORAGE_URI (e.g. redis://host:6379/0)."
            )

    # Ensure instance folder exists for SQLite storage
    try:
        Path(app.instance_path).mkdir(parents=True, exist_ok=True)
    except OSError:
        pass

    # Configure logging
    logging.basicConfig(
        level=getattr(logging, app.config.get("LOG_LEVEL", "INFO")),
        format="%(asctime)s [%(levelname)s] in %(module)s: %(message)s"
    )

    # Initialize extensions
    db.init_app(app)
    migrate.init_app(app, db)
    cors.init_app(app, resources={r"/api/*": {"origins": app.config.get("CORS_ORIGINS", [])}})
    limiter.init_app(app)
    jwt.init_app(app)

    # Configure JWT callbacks for blocklist and custom error envelopes
    _setup_jwt_callbacks(jwt)

    # Register centralized error handlers
    register_error_handlers(app)

    # Start lightweight in-process safety scheduler (skipped in TESTING)
    from app.services.background_scheduler import start_background_safety_scheduler
    start_background_safety_scheduler(app)

    # Register Blueprints with /api/v1 version prefix
    api_prefix = f"/api/{app.config.get('API_VERSION', 'v1')}"
    app.register_blueprint(health_bp, url_prefix=api_prefix)
    app.register_blueprint(auth_bp, url_prefix=f"{api_prefix}/auth")
    app.register_blueprint(profile_bp, url_prefix=f"{api_prefix}/profile")
    app.register_blueprint(contacts_bp, url_prefix=f"{api_prefix}/contacts")
    app.register_blueprint(journeys_bp, url_prefix=f"{api_prefix}/journeys")
    app.register_blueprint(checkins_bp, url_prefix=f"{api_prefix}/checkins")
    app.register_blueprint(emergency_bp, url_prefix=f"{api_prefix}/emergency-events")
    app.register_blueprint(parent_bp, url_prefix=f"{api_prefix}/parent")
    app.register_blueprint(tracking_bp)

    @app.route("/", methods=["GET"])
    def index():
        return api_response(
            data={
                "service": "JOURNEX Backend API",
                "api_prefix": api_prefix,
                "health": f"{api_prefix}/health",
            },
            message="JOURNEX Backend API is running.",
            status_code=200,
        )

    return app

def _setup_jwt_callbacks(jwt_manager):
    """Register token revocation checking and standardized JSON error callbacks for JWT."""

    @jwt_manager.token_in_blocklist_loader
    def check_if_token_revoked(_jwt_header, jwt_payload: dict):
        jti = jwt_payload.get("jti")
        token = db.session.query(TokenBlocklist.id).filter_by(jti=jti).scalar()
        if token is not None:
            return True

        identity = jwt_payload.get("sub")
        if identity and str(identity).isdigit():
            user = db.session.get(User, int(identity))
            if not user or not user.is_active:
                return True
            token_version = jwt_payload.get("tv")
            if token_version is not None and int(token_version) < int(user.token_version or 0):
                return True
            if token_version is None and user.password_changed_at is not None:
                iat = jwt_payload.get("iat")
                if iat is not None:
                    pwd_ts = int(user.password_changed_at.timestamp())
                    if int(iat) < pwd_ts:
                        return True
        return False

    @jwt_manager.user_lookup_loader
    def user_lookup_callback(_jwt_header, jwt_data: dict):
        identity = jwt_data.get("sub")
        if not identity or not str(identity).isdigit():
            return None
        return db.session.get(User, int(identity))

    @jwt_manager.expired_token_loader
    def expired_token_callback(_jwt_header, _jwt_payload):
        return api_response(
            data=None,
            message="Token has expired. Please log in or refresh your session.",
            status_code=401,
            success=False,
            errors={"code": "TOKEN_EXPIRED", "description": "The JWT token has expired."}
        )

    @jwt_manager.invalid_token_loader
    def invalid_token_callback(error_str):
        return api_response(
            data=None,
            message="Invalid token signature or formatting.",
            status_code=401,
            success=False,
            errors={"code": "TOKEN_INVALID", "description": str(error_str)}
        )

    @jwt_manager.unauthorized_loader
    def missing_token_callback(error_str):
        return api_response(
            data=None,
            message="Authorization token is required to access this resource.",
            status_code=401,
            success=False,
            errors={"code": "AUTHORIZATION_REQUIRED", "description": str(error_str)}
        )

    @jwt_manager.revoked_token_loader
    def revoked_token_callback(_jwt_header, _jwt_payload):
        return api_response(
            data=None,
            message="Token has been revoked. Session is terminated.",
            status_code=401,
            success=False,
            errors={"code": "TOKEN_REVOKED", "description": "The token is in the revocation blocklist."}
        )
