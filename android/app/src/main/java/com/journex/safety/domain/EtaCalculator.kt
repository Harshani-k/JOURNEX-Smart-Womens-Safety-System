package com.journex.safety.domain

import com.journex.safety.data.remote.model.RoutePreview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class TransitRoutingSupport {
    /** Directly modeled by OSRM driving profile (no live traffic). */
    OSRM_DRIVING,
    /** Uses OSRM driving road route as an approximation (no bus stops or live traffic). */
    OSRM_ROAD_ESTIMATE,
    /** Public OSRM demo serves car speeds on /foot, so walk time uses real OSRM road distance / avg walking pace. */
    OSRM_DISTANCE_WALK_ESTIMATE,
    /** Rail timetables are unavailable from OSRM; never fabricate a train ETA. */
    UNSUPPORTED
}

data class EtaCalculationResult(
    val transitMode: String,
    val support: TransitRoutingSupport,
    val routeDistanceMeters: Double,
    val durationSeconds: Double,
    val durationMinutes: Int,
    val calculatedAtMs: Long,
    val arrivalTimeMs: Long,
    val formattedArrivalTime: String,
    val formattedDuration: String,
    val formattedDistance: String,
    val formattedCalculatedAt: String,
    val crossesMidnight: Boolean,
    val dayOffset: Long,
    val hasLiveTraffic: Boolean,
    val profileDisclaimer: String
)

/**
 * Pure domain calculator for dynamic ETA using:
 *   ETA = currentDeviceTime + estimatedTravelDuration
 *
 * Truthfulness rules:
 * - Uses device local [ZoneId] (injectable for deterministic timezone/midnight tests).
 * - Never fabricates an ETA when route data is missing or invalid.
 * - Explicitly labels public OSRM durations as estimates without live traffic.
 * - Clearly discloses that public OSRM demo serves driving speeds for all road profiles.
 */
object EtaCalculator {

    // Conservative average urban walking speed (~4.8 km/h = 1.333 m/s) applied ONLY to real OSRM road distance.
    const val WALK_SPEED_METERS_PER_SECOND = 4.8 * 1000.0 / 3600.0

    fun resolveTransitSupport(transitMode: String): TransitRoutingSupport {
        return when (transitMode.trim().lowercase(Locale.US)) {
            "walk" -> TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE
            "bus" -> TransitRoutingSupport.OSRM_ROAD_ESTIMATE
            "train" -> TransitRoutingSupport.UNSUPPORTED
            "auto / cab", "personal car" -> TransitRoutingSupport.OSRM_DRIVING
            else -> TransitRoutingSupport.OSRM_DRIVING
        }
    }

    /**
     * Maps a JOURNEX transit mode to the OSRM profile actually supported by the public OSRM demo server.
     * Note: Live probing of `router.project-osrm.org` confirmed `/driving`, `/foot`, and `/cycling`
     * all return identical car-speed results, so we request `driving` for road geometry/distance
     * and transparently adjust & label walking/bus estimates.
     */
    fun osrmProfileForMode(transitMode: String): String? {
        return when (resolveTransitSupport(transitMode)) {
            TransitRoutingSupport.UNSUPPORTED -> null
            TransitRoutingSupport.OSRM_DRIVING,
            TransitRoutingSupport.OSRM_ROAD_ESTIMATE,
            TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE -> "driving"
        }
    }

    /**
     * Calculates [EtaCalculationResult] from a valid [RoutePreview] and [nowMs].
     * Returns `null` if the mode is unsupported or route distance/duration are invalid.
     */
    fun calculate(
        route: RoutePreview,
        transitMode: String,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): EtaCalculationResult? {
        val support = resolveTransitSupport(transitMode)
        if (support == TransitRoutingSupport.UNSUPPORTED) return null
        if (!route.distanceMeters.isFinite() || route.distanceMeters <= 0.0) return null
        if (!route.durationSeconds.isFinite() || route.durationSeconds <= 0.0) return null

        val effectiveDurationSeconds = when (support) {
            TransitRoutingSupport.OSRM_DRIVING -> route.durationSeconds
            TransitRoutingSupport.OSRM_ROAD_ESTIMATE -> route.durationSeconds
            TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE ->
                route.distanceMeters / WALK_SPEED_METERS_PER_SECOND
            TransitRoutingSupport.UNSUPPORTED -> return null
        }

        val rawDurationMinutes = ceil(effectiveDurationSeconds / 60.0).toInt().coerceAtLeast(1)
        val arrivalTimeMs = nowMs + (effectiveDurationSeconds * 1000.0).roundToLong()

        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val arrivalZdt = Instant.ofEpochMilli(arrivalTimeMs).atZone(zoneId)
        val dayOffset = ChronoUnit.DAYS.between(nowZdt.toLocalDate(), arrivalZdt.toLocalDate())
        val crossesMidnight = dayOffset > 0L

        // Keep displayed duration strictly consistent with displayed clock difference
        // (e.g. "Updated 8:00 PM" + "5 min" = "8:05 PM", never "6 min" vs "8:05 PM").
        val clockDiffMinutes = ChronoUnit.MINUTES.between(
            nowZdt.truncatedTo(ChronoUnit.MINUTES),
            arrivalZdt.truncatedTo(ChronoUnit.MINUTES)
        ).toInt()
        val durationMinutes = if (clockDiffMinutes >= 1) clockDiffMinutes else rawDurationMinutes

        val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", locale)
        val arrivalBase = timeFormatter.format(arrivalZdt)
        val formattedArrival = when {
            dayOffset == 1L -> "$arrivalBase (+1 day)"
            dayOffset > 1L -> "$arrivalBase (+$dayOffset days)"
            else -> arrivalBase
        }
        val formattedCalculatedAt = timeFormatter.format(nowZdt)

        val disclaimer = when (support) {
            TransitRoutingSupport.OSRM_DRIVING ->
                "Estimate without live traffic (OSRM driving profile)."
            TransitRoutingSupport.OSRM_ROAD_ESTIMATE ->
                "Road estimate without live traffic or bus stops (OSRM driving profile)."
            TransitRoutingSupport.OSRM_DISTANCE_WALK_ESTIMATE ->
                "Walk estimate from road distance (~4.8 km/h; no live traffic or dedicated foot profile on public OSRM)."
            TransitRoutingSupport.UNSUPPORTED ->
                "Rail timetable ETA unavailable. Set your expected arrival time manually."
        }

        return EtaCalculationResult(
            transitMode = transitMode,
            support = support,
            routeDistanceMeters = route.distanceMeters,
            durationSeconds = effectiveDurationSeconds,
            durationMinutes = durationMinutes,
            calculatedAtMs = nowMs,
            arrivalTimeMs = arrivalTimeMs,
            formattedArrivalTime = formattedArrival,
            formattedDuration = formatDurationMinutes(durationMinutes),
            formattedDistance = formatDistanceMeters(route.distanceMeters),
            formattedCalculatedAt = formattedCalculatedAt,
            crossesMidnight = crossesMidnight,
            dayOffset = dayOffset,
            hasLiveTraffic = false,
            profileDisclaimer = disclaimer
        )
    }

    /**
     * Formats an arrival timestamp in the given local [zoneId] relative to [nowMs].
     * Ensures countdown and displayed clock arrival stay consistent.
     */
    fun formatArrivalTimestamp(
        arrivalTimeMs: Long,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val arrivalZdt = Instant.ofEpochMilli(arrivalTimeMs).atZone(zoneId)
        val dayOffset = ChronoUnit.DAYS.between(nowZdt.toLocalDate(), arrivalZdt.toLocalDate())
        val base = DateTimeFormatter.ofPattern("h:mm a", locale).format(arrivalZdt)
        return when {
            dayOffset == 1L -> "$base (+1 day)"
            dayOffset > 1L -> "$base (+$dayOffset days)"
            else -> base
        }
    }

    /**
     * Calculates remaining whole minutes until [arrivalTimeMs] from [nowMs].
     * Clamped at 0 when overdue.
     */
    fun remainingMinutes(arrivalTimeMs: Long, nowMs: Long): Int {
        val diffMs = arrivalTimeMs - nowMs
        if (diffMs <= 0L) return 0
        return ceil(diffMs / 60_000.0).toInt()
    }

    fun formatDurationMinutes(minutes: Int): String {
        val safe = minutes.coerceAtLeast(1)
        val hrs = safe / 60
        val rem = safe % 60
        return when {
            hrs == 0 -> "$rem min"
            rem == 0 -> if (hrs == 1) "1 hr" else "$hrs hrs"
            else -> "$hrs hr $rem min"
        }
    }

    /**
     * Converts OSRM metres to kilometres using `distanceMeters / 1000.0`.
     */
    fun metersToKm(meters: Double): Double = meters / 1000.0

    /**
     * Formats route distance consistently in kilometres with one decimal place (e.g. `3.5 km`).
     */
    fun formatDistanceMeters(meters: Double): String {
        if (!meters.isFinite() || meters < 0.0) return "—"
        return String.format(Locale.US, "%.1f km", metersToKm(meters))
    }
}
