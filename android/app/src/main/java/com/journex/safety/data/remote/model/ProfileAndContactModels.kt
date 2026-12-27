package com.journex.safety.data.remote.model

import com.google.gson.annotations.SerializedName

data class SafetyProfileDto(
    @SerializedName("id") val id: Long,
    @SerializedName("display_name") val displayName: String,
    @SerializedName("preferred_language") val preferredLanguage: String = "en",
    @SerializedName("emergency_message") val emergencyMessage: String,
    @SerializedName("additional_safety_notes") val additionalSafetyNotes: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null
)

data class SafetyProfileRequest(
    @SerializedName("display_name") val displayName: String,
    @SerializedName("preferred_language") val preferredLanguage: String = "en",
    @SerializedName("emergency_message") val emergencyMessage: String,
    @SerializedName("additional_safety_notes") val additionalSafetyNotes: String? = null
)

data class TrustedContactDto(
    @SerializedName("id") val id: Long,
    @SerializedName("contact_name") val contactName: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("priority") val priority: Int = 1,
    @SerializedName("is_primary") val isPrimary: Boolean = false,
    @SerializedName("consent_status") val consentStatus: String = "PENDING",
    @SerializedName("verified_at") val verifiedAt: String? = null,
    @SerializedName("parent_user_id") val parentUserId: Int? = null,
    @SerializedName("invite_code") val inviteCode: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null
)

data class TrustedContactCreateRequest(
    @SerializedName("contact_name") val contactName: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("priority") val priority: Int = 1,
    @SerializedName("is_primary") val isPrimary: Boolean = false
)

data class ContactInviteCodeDto(
    @SerializedName("contact_id") val contactId: Long,
    @SerializedName("contact_name") val contactName: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("invite_code") val inviteCode: String,
    @SerializedName("consent_status") val consentStatus: String,
    @SerializedName("is_linked") val isLinked: Boolean
)
