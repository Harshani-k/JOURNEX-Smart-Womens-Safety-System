package com.journex.safety.data.remote.model

import com.google.gson.annotations.SerializedName

data class JourneyPlaceDto(
    @SerializedName("name") val name: String,
    @SerializedName("address") val address: String,
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("longitude") val longitude: Double? = null
)

data class JourneyDto(
    @SerializedName("id") val id: Long,
    @SerializedName("journey_title") val journeyTitle: String,
    @SerializedName("start_location") val startLocation: JourneyPlaceDto,
    @SerializedName("destination") val destination: JourneyPlaceDto,
    @SerializedName("planned_start_time") val plannedStartTime: String? = null,
    @SerializedName("expected_arrival_time") val expectedArrivalTime: String? = null,
    @SerializedName("actual_start_time") val actualStartTime: String? = null,
    @SerializedName("actual_arrival_time") val actualArrivalTime: String? = null,
    @SerializedName("status") val status: String,
    @SerializedName("cancellation_reason") val cancellationReason: String? = null,
    @SerializedName("is_delayed") val isDelayed: Boolean = false,
    @SerializedName("delayed_at") val delayedAt: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null
)

data class JourneyCreateRequest(
    @SerializedName("journey_title") val journeyTitle: String,
    @SerializedName("start_location_name") val startLocationName: String,
    @SerializedName("start_location_address") val startLocationAddress: String,
    @SerializedName("start_latitude") val startLatitude: Double? = null,
    @SerializedName("start_longitude") val startLongitude: Double? = null,
    @SerializedName("destination_name") val destinationName: String,
    @SerializedName("destination_address") val destinationAddress: String,
    @SerializedName("destination_latitude") val destinationLatitude: Double? = null,
    @SerializedName("destination_longitude") val destinationLongitude: Double? = null,
    @SerializedName("planned_start_time") val plannedStartTime: String,
    @SerializedName("expected_arrival_time") val expectedArrivalTime: String
)

data class JourneyCancelRequest(
    @SerializedName("cancellation_reason") val cancellationReason: String? = null
)

data class JourneyListResponseData(
    @SerializedName("journeys") val journeys: List<JourneyDto> = emptyList()
)
