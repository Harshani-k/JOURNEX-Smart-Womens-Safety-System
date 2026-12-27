package com.journex.safety.data.remote.model

/**
 * Represents a single geocoding search suggestion from OpenStreetMap Nominatim,
 * Photon (OSM fuzzy fallback), or optional Google Geocoding API.
 */
data class PlaceSuggestion(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val fullText: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Int? = null,
    val provider: String = PROVIDER_NOMINATIM
) {
    companion object {
        const val PROVIDER_NOMINATIM = "Nominatim (OSM)"
        const val PROVIDER_PHOTON = "Photon (OSM)"
        const val PROVIDER_GOOGLE = "Google Geocoding"
        const val PROVIDER_MAP_PIN = "OSM Map Pin"
    }
}

/**
 * Represents a resolved destination selected via India-wide geocoding search or OpenStreetMap pin drop.
 * Contains real fields required for JOURNEX route corridor monitoring.
 */
data class SelectedDestination(
    val name: String,
    val formattedAddress: String,
    val latitude: Double,
    val longitude: Double,
    val placeId: String,
    val source: DestinationSource = DestinationSource.NOMINATIM,
    val provider: String = when (source) {
        DestinationSource.NOMINATIM -> PlaceSuggestion.PROVIDER_NOMINATIM
        DestinationSource.PHOTON -> PlaceSuggestion.PROVIDER_PHOTON
        DestinationSource.GOOGLE_GEOCODING -> PlaceSuggestion.PROVIDER_GOOGLE
        DestinationSource.MAP_PIN -> PlaceSuggestion.PROVIDER_MAP_PIN
    }
) {
    fun hasValidCoordinates(): Boolean {
        return latitude in -90.0..90.0 &&
            longitude in -180.0..180.0 &&
            !latitude.isNaN() &&
            !longitude.isNaN() &&
            !latitude.isInfinite() &&
            !longitude.isInfinite()
    }

    /**
     * Truncates destination name to match Flask backend validator constraints (2..150 chars).
     */
    fun toBackendName(): String {
        val trimmed = name.trim()
        return if (trimmed.length > BACKEND_MAX_NAME_LEN) {
            trimmed.take(BACKEND_MAX_NAME_LEN).trimEnd()
        } else {
            trimmed
        }
    }

    /**
     * Truncates formatted address to match Flask backend validator constraints (2..255 chars).
     */
    fun toBackendAddress(): String {
        val base = formattedAddress.trim().ifBlank { name.trim() }
        return if (base.length > BACKEND_MAX_ADDRESS_LEN) {
            base.take(BACKEND_MAX_ADDRESS_LEN).trimEnd()
        } else {
            base
        }
    }

    companion object {
        const val BACKEND_MAX_NAME_LEN = 150
        const val BACKEND_MAX_ADDRESS_LEN = 255
    }
}

enum class DestinationSource {
    NOMINATIM,
    PHOTON,
    GOOGLE_GEOCODING,
    MAP_PIN
}

/**
 * Simple coordinate pair used for OSRM route preview geometry.
 */
data class RoutePoint(
    val latitude: Double,
    val longitude: Double
)

/**
 * Preview route returned by the public OSRM routing server.
 * Note: Public OSRM provides no live traffic data and serves driving speeds for road profiles.
 * JOURNEX backend route deviation detection continues to use its 300m corridor / 50m accuracy / 1-valid-fix rule.
 */
data class RoutePreview(
    val points: List<RoutePoint>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val profile: String,
    val routeIndex: Int = 0,
    val label: String = ""
) {
    val distanceKm: Double
        get() = distanceMeters / 1000.0

    val durationMinutes: Int
        get() = (durationSeconds / 60.0).toInt().coerceAtLeast(1)
}
