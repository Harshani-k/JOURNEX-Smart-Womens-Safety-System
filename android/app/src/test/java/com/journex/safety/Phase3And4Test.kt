package com.journex.safety

import com.journex.safety.domain.RouteSafetyScorer
import com.journex.safety.utils.ShakeDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3And4Test {

    @Test
    fun routeSafetyScorer_scoresDayVsNightCorrectly() {
        val dayScore = RouteSafetyScorer.evaluate(
            distanceKm = 5.0,
            etaMinutes = 15,
            hourOfDay = 14,
            nearbySafePlacesCount = 6
        )
        assertTrue(dayScore.score >= 75)
        assertEquals("High Safety", dayScore.label)

        val nightLongScore = RouteSafetyScorer.evaluate(
            distanceKm = 30.0,
            etaMinutes = 75,
            hourOfDay = 23,
            nearbySafePlacesCount = 0
        )
        assertTrue(nightLongScore.score < dayScore.score)
        assertEquals("Elevated Risk", nightLongScore.label)
    }

    @Test
    fun shakeDetector_detectsStrongAccelerationOnly() {
        assertFalse(ShakeDetector.isShakeMagnitudeExceeded(0.0f, 9.81f, 0.0f)) // normal gravity (~1G)
        assertTrue(ShakeDetector.isShakeMagnitudeExceeded(20.0f, 20.0f, 10.0f)) // ~3.0G > 2.6G
    }
}
