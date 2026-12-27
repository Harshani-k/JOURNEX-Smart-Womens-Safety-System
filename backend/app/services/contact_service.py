import logging
import secrets
import string
from datetime import datetime, timezone
from typing import List, Dict, Any
from app.extensions import db
from app.models.trusted_contact import TrustedContact
from app.models.user import User
from app.utils.exceptions import NotFoundException, ConflictException, BadRequestException

logger = logging.getLogger(__name__)

MAX_TRUSTED_CONTACTS = 5

def _generate_invite_code() -> str:
    """Generate cryptographically secure 8-character invitation code."""
    chars = string.ascii_uppercase + string.digits
    # Exclude ambiguous characters (0, O, 1, I)
    clean_chars = [c for c in chars if c not in ("0", "O", "1", "I")]
    return "JX" + "".join(secrets.choice(clean_chars) for _ in range(6))

class ContactService:
    """Business logic for Managing Trusted Emergency Contacts."""

    @staticmethod
    def list_contacts(user_id: int) -> List[Dict[str, Any]]:
        """Return all contacts for authenticated user, sorted by priority."""
        contacts = (
            TrustedContact.query.filter_by(user_id=user_id)
            .order_by(TrustedContact.priority.asc(), TrustedContact.id.asc())
            .all()
        )
        return [contact.to_dict() for contact in contacts]

    @staticmethod
    def get_contact(user_id: int, contact_id: int) -> Dict[str, Any]:
        """Fetch an individual contact ensuring ownership check."""
        contact = TrustedContact.query.filter_by(id=contact_id, user_id=user_id).first()
        if not contact:
            raise NotFoundException("Trusted contact not found.")
        return contact.to_dict()

    @staticmethod
    def add_contact(user_id: int, data: dict) -> Dict[str, Any]:
        """Add a new contact under max 5 contacts quota and unique phone constraint."""
        count = TrustedContact.query.filter_by(user_id=user_id).count()
        if count >= MAX_TRUSTED_CONTACTS:
            raise BadRequestException(f"Maximum limit of {MAX_TRUSTED_CONTACTS} trusted contacts reached.")

        duplicate = TrustedContact.query.filter_by(user_id=user_id, phone_number=data["phone_number"]).first()
        if duplicate:
            raise ConflictException(f"A trusted contact with phone number '{data['phone_number']}' already exists.")

        is_primary = data.get("is_primary", False)
        # Auto-designate first contact as primary if not specified
        if count == 0 and "is_primary" not in data:
            is_primary = True

        if is_primary:
            TrustedContact.query.filter_by(user_id=user_id).update({"is_primary": False})

        code = _generate_invite_code()
        while TrustedContact.query.filter_by(invite_code=code).first():
            code = _generate_invite_code()

        contact = TrustedContact(
            user_id=user_id,
            contact_name=data["contact_name"],
            phone_number=data["phone_number"],
            relationship=data["relationship"],
            priority=data.get("priority", 1),
            is_primary=is_primary,
            consent_status="PENDING",
            invite_code=code
        )

        db.session.add(contact)
        db.session.commit()
        logger.info("Added trusted contact id=%d for user_id=%d", contact.id, user_id)
        return contact.to_dict()

    @staticmethod
    def update_contact(user_id: int, contact_id: int, data: dict) -> Dict[str, Any]:
        """Update contact fields with ownership and phone uniqueness verification."""
        contact = TrustedContact.query.filter_by(id=contact_id, user_id=user_id).first()
        if not contact:
            raise NotFoundException("Trusted contact not found.")

        if "phone_number" in data and data["phone_number"] != contact.phone_number:
            duplicate = TrustedContact.query.filter(
                TrustedContact.user_id == user_id,
                TrustedContact.id != contact_id,
                TrustedContact.phone_number == data["phone_number"]
            ).first()
            if duplicate:
                raise ConflictException(f"A trusted contact with phone number '{data['phone_number']}' already exists.")
            contact.phone_number = data["phone_number"]

        if "contact_name" in data:
            contact.contact_name = data["contact_name"]
        if "relationship" in data:
            contact.relationship = data["relationship"]
        if "priority" in data:
            contact.priority = data["priority"]

        if "is_primary" in data:
            if data["is_primary"]:
                TrustedContact.query.filter(
                    TrustedContact.user_id == user_id,
                    TrustedContact.id != contact_id
                ).update({"is_primary": False})
                contact.is_primary = True
            else:
                contact.is_primary = False

        db.session.commit()
        logger.info("Updated contact id=%d for user_id=%d", contact_id, user_id)
        return contact.to_dict()

    @staticmethod
    def delete_contact(user_id: int, contact_id: int) -> None:
        """Delete contact with automatic primary promotion if needed."""
        contact = TrustedContact.query.filter_by(id=contact_id, user_id=user_id).first()
        if not contact:
            raise NotFoundException("Trusted contact not found.")

        was_primary = contact.is_primary
        db.session.delete(contact)
        db.session.commit()

        if was_primary:
            remaining = (
                TrustedContact.query.filter_by(user_id=user_id)
                .order_by(TrustedContact.priority.asc())
                .first()
            )
            if remaining:
                remaining.is_primary = True
                db.session.commit()

        logger.info("Deleted contact id=%d for user_id=%d", contact_id, user_id)

    @staticmethod
    def set_primary_contact(user_id: int, contact_id: int) -> Dict[str, Any]:
        """Atomically promote contact to primary and demote all other contacts."""
        contact = TrustedContact.query.filter_by(id=contact_id, user_id=user_id).first()
        if not contact:
            raise NotFoundException("Trusted contact not found.")

        TrustedContact.query.filter_by(user_id=user_id).update({"is_primary": False})
        contact.is_primary = True
        db.session.commit()

        logger.info("Set contact id=%d as primary for user_id=%d", contact_id, user_id)
        return contact.to_dict()

    @staticmethod
    def get_or_create_invite_code(user_id: int, contact_id: int) -> Dict[str, Any]:
        """Fetch or generate a secure invitation code for parent linkage."""
        contact = TrustedContact.query.filter_by(id=contact_id, user_id=user_id).first()
        if not contact:
            raise NotFoundException("Trusted contact not found.")

        if not contact.invite_code:
            code = _generate_invite_code()
            while TrustedContact.query.filter_by(invite_code=code).first():
                code = _generate_invite_code()
            contact.invite_code = code
            db.session.commit()

        return {
            "contact_id": contact.id,
            "contact_name": contact.contact_name,
            "relationship": contact.relationship,
            "invite_code": contact.invite_code,
            "consent_status": contact.consent_status,
            "is_linked": contact.parent_user_id is not None
        }

    @staticmethod
    def link_guardian(parent_user_id: int, invite_code: str) -> Dict[str, Any]:
        """Securely link a guardian/parent account to a user via invitation code."""
        parent = db.session.get(User, parent_user_id)
        if not parent or not parent.is_active:
            raise NotFoundException("Parent account not found or inactive.")
        if parent.role != "PARENT":
            raise BadRequestException("Only accounts with role PARENT can link as guardians.")

        code_upper = invite_code.strip().upper()
        contact = TrustedContact.query.filter_by(invite_code=code_upper).first()
        if not contact:
            raise NotFoundException("Invalid invitation code. Please check the code provided by the user.")

        if contact.user_id == parent_user_id:
            raise BadRequestException("A user cannot link to their own profile as a guardian.")

        if contact.parent_user_id and contact.parent_user_id != parent_user_id:
            raise ConflictException("This invitation code has already been linked to another parent account.")

        contact.parent_user_id = parent_user_id
        contact.consent_status = "ACCEPTED"
        contact.verified_at = datetime.now(timezone.utc)
        db.session.commit()

        logger.info(
            "Linked parent id=%d to user id=%d via contact id=%d",
            parent_user_id, contact.user_id, contact.id
        )

        return {
            "contact_id": contact.id,
            "user_id": contact.user.id,
            "user_full_name": contact.user.full_name,
            "user_phone": contact.user.phone_number,
            "relationship": contact.relationship,
            "consent_status": contact.consent_status,
            "verified_at": contact.verified_at.isoformat()
        }
