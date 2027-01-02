package com.journex.safety

import com.journex.safety.utils.SmsAndCallHelper
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2SmsCallTest {

    @Test
    fun buildEmergencySmsBody_includesMapsLinkWhenCoordsPresent() {
        val body = SmsAndCallHelper.buildEmergencySmsBody(
            userName = "Ananya",
            triggerType = "MANUAL_SOS",
            latitude = 11.01680,
            longitude = 76.95580
        )
        assertTrue(body.contains("Ananya"))
        assertTrue(body.contains("MANUAL_SOS"))
        assertTrue(body.contains("https://maps.google.com/?q=11.01680,76.95580"))
        assertTrue(body.length <= 160)
    }

    @Test
    fun buildEmergencySmsBody_handlesMissingCoordsGracefully() {
        val body = SmsAndCallHelper.buildEmergencySmsBody(
            userName = "",
            triggerType = "SILENT_ALERT",
            latitude = null,
            longitude = null
        )
        assertTrue(body.contains("Traveler"))
        assertTrue(body.contains("Location unavailable"))
    }
}
