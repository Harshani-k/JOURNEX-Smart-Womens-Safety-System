import logging
from flask import Blueprint, request
from flask_jwt_extended import jwt_required, get_jwt_identity
from app.utils.decorators import role_required
from app.services.parent_service import ParentService
from app.utils.validators import validate_parent_link_payload
from app.utils.response import api_response
from app.utils.exceptions import BadRequestException

logger = logging.getLogger(__name__)

parent_bp = Blueprint("parent", __name__)

@parent_bp.route("/linked-users", methods=["GET"])
@role_required("PARENT")
def get_linked_users():
    """Retrieve all users authorized and linked to this parent."""
    parent_id = int(get_jwt_identity())
    linked_users = ParentService.get_linked_users(parent_id)
    return api_response(
        data=linked_users,
        message="Linked users retrieved successfully.",
        status_code=200,
        success=True
    )

@parent_bp.route("/link", methods=["POST"])
@role_required("PARENT")
def link_user():
    """Link a user to this parent using an invitation code."""
    parent_id = int(get_jwt_identity())
    payload = request.get_json(silent=True)
    is_valid, error_msg, cleaned = validate_parent_link_payload(payload)
    if not is_valid:
        raise BadRequestException(error_msg)

    result = ParentService.link_user_by_invite(parent_id, cleaned["invite_code"])
    return api_response(
        data=result,
        message="User successfully linked to guardian account.",
        status_code=200,
        success=True
    )

@parent_bp.route("/dashboard", methods=["GET"])
@role_required("PARENT")
def get_dashboard():
    """Retrieve the aggregated parent safety dashboard for linked users."""
    parent_id = int(get_jwt_identity())
    target_user_id = request.args.get("user_id", type=int)

    dashboard_data = ParentService.get_parent_dashboard(parent_id, target_user_id)
    return api_response(
        data=dashboard_data,
        message="Parent dashboard data retrieved successfully.",
        status_code=200,
        success=True
    )

@parent_bp.route("/linked-users/<int:user_id>/history", methods=["GET"])
@role_required("PARENT")
def get_linked_user_history(user_id: int):
    """Retrieve journey history for a specific linked family member."""
    parent_id = int(get_jwt_identity())
    page = max(1, request.args.get("page", 1, type=int) or 1)
    per_page = request.args.get("per_page", 10, type=int) or 10
    per_page = max(1, min(50, per_page))

    history = ParentService.get_parent_history(parent_id, user_id, page=page, per_page=per_page)
    return api_response(
        data=history,
        message="Journey history retrieved successfully.",
        status_code=200,
        success=True
    )
