from functools import wraps
from flask_jwt_extended import verify_jwt_in_request, get_jwt, get_jwt_identity
from app.utils.exceptions import ForbiddenException
from app.models.user import User
from app.extensions import db

def role_required(*allowed_roles):
    """
    Decorator to restrict endpoint access based on authenticated user's role.
    Verifies JWT token claims first, falls back to User database entity if claim is missing.
    Raises ForbiddenException (403) if user role is not authorized.
    """
    def decorator(fn):
        @wraps(fn)
        def wrapper(*args, **kwargs):
            verify_jwt_in_request()
            claims = get_jwt()
            role = claims.get("role")
            if not role:
                identity = get_jwt_identity()
                if identity and str(identity).isdigit():
                    user = db.session.get(User, int(identity))
                    if user:
                        role = user.role
            if not role or role not in allowed_roles:
                raise ForbiddenException(
                    f"Forbidden: Account role '{role}' is not authorized to access this resource. Required: {list(allowed_roles)}"
                )
            return fn(*args, **kwargs)
        return wrapper
    return decorator
