package com.journex.safety.domain

import java.util.Calendar

data class RouteSafetyScore(
    val score: Int,
    val label: String,
    val summary: String
)

/**
 * Preventive route safety scorer combining travel hour, distance, and safe-haven density.
 */
object RouteSafetyScorer {

    fun evaluate(
        distanceKm: Double,
        etaMinutes: Int,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        nearbySafePlacesCount: Int = 3
    ): RouteSafetyScore {
        var score = 92

        val isNight = hourOfDay >= 21 || hourOfDay < 6
        if (isNight) score -= 22

        if (distanceKm > 25.0) score -= 10
        else if (distanceKm > 10.0) score -= 5

        if (etaMinutes > 60) score -= 8

        if (nearbySafePlacesCount >= 5) score += 5
        else if (nearbySafePlacesCount == 0) score -= 10

        val clamped = score.coerceIn(15, 100)
        val label = when {
            clamped >= 75 -> "High Safety"
            clamped >= 50 -> "Moderate Caution"
            else -> "Elevated Risk"
        }

        val reasons = buildList {
            if (isNight) add("late-night travel")
            if (distanceKm > 10.0) add(String.format("%.1f km corridor", distanceKm))
            if (nearbySafePlacesCount > 0) add("$nearbySafePlacesCount nearby safe havens")
        }

        val summary = if (reasons.isEmpty()) {
            "Standard daytime corridor with active check-in monitoring."
        } else {
            "Scored $clamped/100 based on ${reasons.joinToString(", ")}."
        }

        return RouteSafetyScore(score = clamped, label = label, summary = summary)
    }
}
