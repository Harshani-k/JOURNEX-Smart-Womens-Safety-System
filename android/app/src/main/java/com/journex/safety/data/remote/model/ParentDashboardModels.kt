package com.journex.safety.data.remote.model

import com.google.gson.annotations.SerializedName

data class ParentLinkRequest(
    @SerializedName("invite_code") val inviteCode: String
)

data class ParentLinkResponse(
    @SerializedName("contact_id") val contactId: Long,
    @SerializedName("user_id") val userId: Int,
    @SerializedName("user_full_name") val userFullName: String,
    @SerializedName("user_phone") val userPhone: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("consent_status") val consentStatus: String,
    @SerializedName("verified_at") val verifiedAt: String?
)

data class LinkedUserSummary(
    @SerializedName("contact_id") val contactId: Long,
    @SerializedName("user_id") val userId: Int,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("is_primary") val isPrimary: Boolean,
    @SerializedName("consent_status") val consentStatus: String,
    @SerializedName("verified_at") val verifiedAt: String?
)

data class LocationInfo(
    @SerializedName("name") val name: String,
    @SerializedName("address") val address: String
)

data class ParentActiveJourneyDto(
    @SerializedName("journey_id") val journeyId: Long,
    @SerializedName("title") val title: String,
    @SerializedName("status") val status: String,
    @SerializedName("start_location") val startLocation: LocationInfo?,
    @SerializedName("destination") val destination: LocationInfo?,
    @SerializedName("planned_start_time") val plannedStartTime: String?,
    @SerializedName("actual_start_time") val actualStartTime: String?,
    @SerializedName("expected_arrival_time") val expectedArrivalTime: String?,
    @SerializedName("is_active") val isActive: Boolean = true
)

data class ParentLatestLocationDto(
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double,
    @SerializedName("speed") val speed: Double? = null,
    @SerializedName("speed_kmh") val speedKmh: Double? = null,
    @SerializedName("accuracy") val accuracy: Double? = null,
    @SerializedName("bearing") val bearing: Double? = null,
    @SerializedName("altitude") val altitude: Double? = null,
    @SerializedName("recorded_at") val recordedAt: String?
)

data class ParentMissedCheckInDto(
    @SerializedName("checkin_id") val checkinId: Long,
    @SerializedName("scheduled_at") val scheduledAt: String? = null,
    @SerializedName("deadline_at") val deadlineAt: String? = null
)

data class ParentCheckinStatusDto(
    @SerializedName("checkin_id") val checkinId: Long? = null,
    @SerializedName("status") val status: String,
    @SerializedName("scheduled_at") val scheduledAt: String? = null,
    @SerializedName("deadline_at") val deadlineAt: String? = null,
    @SerializedName("responded_at") val respondedAt: String? = null,
    @SerializedName("response_type") val responseType: String? = null,
    @SerializedName("missed_count") val missedCount: Int = 0,
    @SerializedName("missed_checkins") val missedCheckins: List<ParentMissedCheckInDto> = emptyList(),
    @SerializedName("status_text") val statusText: String? = null
)

data class ParentRiskAnalysisDto(
    @SerializedName("id") val id: Long,
    @SerializedName("risk_score") val riskScore: Float,
    @SerializedName("risk_category") val riskCategory: String,
    @SerializedName("contributing_factors") val contributingFactors: List<RiskContributingFactorDto> = emptyList(),
    @SerializedName("model_version") val modelVersion: String = "1.0.0-rf",
    @SerializedName("analyzed_at") val analyzedAt: String? = null
)

data class ParentEmergencyHistoryItem(
    @SerializedName("event_id") val eventId: Long,
    @SerializedName("journey_id") val journeyId: Long? = null,
    @SerializedName("trigger_type") val triggerType: String,
    @SerializedName("status") val status: String,
    @SerializedName("current_escalation_level") val currentEscalationLevel: Int = 1,
    @SerializedName("trigger_timestamp") val triggerTimestamp: String? = null,
    @SerializedName("cancellation_timestamp") val cancellationTimestamp: String? = null,
    @SerializedName("cancellation_reason") val cancellationReason: String? = null,
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("longitude") val longitude: Double? = null,
    @SerializedName("location_address") val locationAddress: String? = null
)

data class ParentDelayStatusDto(
    @SerializedName("is_delayed") val isDelayed: Boolean,
    @SerializedName("delayed_at") val delayedAt: String? = null,
    @SerializedName("delay_minutes") val delayMinutes: Int = 0,
    @SerializedName("status_text") val statusText: String? = null
)

data class ParentAlertDto(
    @SerializedName("id") val id: Long,
    @SerializedName("severity") val severity: String,
    @SerializedName("status") val status: String,
    @SerializedName("trigger_reason") val triggerReason: String,
    @SerializedName("deviation_distance") val deviationDistance: Double? = null,
    @SerializedName("duration_seconds") val durationSeconds: Int? = null,
    @SerializedName("detected_at") val detectedAt: String?
)

data class ParentEmergencyStatusDto(
    @SerializedName("is_emergency_active") val isEmergencyActive: Boolean,
    @SerializedName("event_id") val eventId: Long? = null,
    @SerializedName("trigger_type") val triggerType: String? = null,
    @SerializedName("status") val status: String = "NORMAL",
    @SerializedName("current_escalation_level") val currentEscalationLevel: Int = 1,
    @SerializedName("max_escalation_level") val maxEscalationLevel: Int = 3,
    @SerializedName("trigger_timestamp") val triggerTimestamp: String? = null,
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("longitude") val longitude: Double? = null,
    @SerializedName("location_address") val locationAddress: String? = null,
    @SerializedName("status_text") val statusText: String? = null
)

data class ParentJourneyHistorySummary(
    @SerializedName("journey_id") val journeyId: Long,
    @SerializedName("title") val title: String,
    @SerializedName("destination") val destination: String,
    @SerializedName("status") val status: String,
    @SerializedName("start_time") val startTime: String?,
    @SerializedName("arrival_time") val arrivalTime: String?,
    @SerializedName("is_delayed") val isDelayed: Boolean = false
)

data class LinkedFamilyMemberSection(
    @SerializedName("user_id") val userId: Int,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("relationship") val relationship: String,
    @SerializedName("is_primary") val isPrimary: Boolean,
    @SerializedName("verified_at") val verifiedAt: String?
)

data class ParentJourneyStatusSection(
    @SerializedName("has_active_journey") val hasActiveJourney: Boolean,
    @SerializedName("journey") val journey: ParentActiveJourneyDto?
)

data class ParentDashboardSections(
    @SerializedName("linked_family_member") val linkedFamilyMember: LinkedFamilyMemberSection?,
    @SerializedName("journey_status") val journeyStatus: ParentJourneyStatusSection?,
    @SerializedName("latest_location") val latestLocation: ParentLatestLocationDto?,
    @SerializedName("last_location_update_time") val lastLocationUpdateTime: String?,
    @SerializedName("checkin_status") val checkinStatus: ParentCheckinStatusDto?,
    @SerializedName("delay_status") val delayStatus: ParentDelayStatusDto?,
    @SerializedName("route_deviation_alerts") val routeDeviationAlerts: List<ParentAlertDto> = emptyList(),
    @SerializedName("unexpected_stop_alerts") val unexpectedStopAlerts: List<ParentAlertDto> = emptyList(),
    @SerializedName("risk_analysis") val riskAnalysis: ParentRiskAnalysisDto? = null,
    @SerializedName("emergency_sos_status") val emergencySosStatus: ParentEmergencyStatusDto?,
    @SerializedName("emergency_history") val emergencyHistory: List<ParentEmergencyHistoryItem> = emptyList(),
    @SerializedName("journey_history") val journeyHistory: List<ParentJourneyHistorySummary> = emptyList()
)

data class ParentDashboardData(
    @SerializedName("has_linked_user") val hasLinkedUser: Boolean,
    @SerializedName("overall_status") val overallStatus: String = "SAFE",
    @SerializedName("server_time") val serverTime: String? = null,
    @SerializedName("last_synced_at") val lastSyncedAt: String? = null,
    @SerializedName("message") val message: String? = null,
    @SerializedName("sections") val sections: ParentDashboardSections? = null
)

data class ParentHistoryItem(
    @SerializedName("journey_id") val journeyId: Long,
    @SerializedName("title") val title: String,
    @SerializedName("start_location") val startLocation: String,
    @SerializedName("destination") val destination: String,
    @SerializedName("status") val status: String,
    @SerializedName("planned_start_time") val plannedStartTime: String?,
    @SerializedName("actual_start_time") val actualStartTime: String?,
    @SerializedName("actual_arrival_time") val actualArrivalTime: String?,
    @SerializedName("is_delayed") val isDelayed: Boolean
)

data class ParentHistoryResponse(
    @SerializedName("items") val items: List<ParentHistoryItem> = emptyList(),
    @SerializedName("total") val total: Int = 0,
    @SerializedName("page") val page: Int = 1,
    @SerializedName("per_page") val perPage: Int = 10,
    @SerializedName("pages") val pages: Int = 1
)
