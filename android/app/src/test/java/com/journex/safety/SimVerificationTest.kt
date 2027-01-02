package com.journex.safety

import com.journex.safety.utils.SimCheckStatus
import com.journex.safety.utils.SimVerificationHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class SimVerificationTest {

    @Test
    fun simVerification_matchesAndBlocksMismatch() {
        assertEquals("9788489198", SimVerificationHelper.normalizeLast10Digits("+91 97884-89198"))
        assertEquals("9788489198", SimVerificationHelper.normalizeLast10Digits("09788489198"))

        val match = SimVerificationHelper.evaluateSimMatch(
            enteredPhone = "9788489198",
            simNumbers = listOf("+919788489198"),
            hasActiveSim = true
        )
        assertEquals(SimCheckStatus.VERIFIED_MATCH, match.status)

        val mismatch = SimVerificationHelper.evaluateSimMatch(
            enteredPhone = "9876543210",
            simNumbers = listOf("+919788489198"),
            hasActiveSim = true
        )
        assertEquals(SimCheckStatus.MISMATCH, mismatch.status)

        val hidden = SimVerificationHelper.evaluateSimMatch(
            enteredPhone = "9788489198",
            simNumbers = listOf("", null),
            hasActiveSim = true
        )
        assertEquals(SimCheckStatus.NUMBER_HIDDEN_BY_CARRIER, hidden.status)

        val noSim = SimVerificationHelper.evaluateSimMatch(
            enteredPhone = "9788489198",
            simNumbers = emptyList(),
            hasActiveSim = false
        )
        assertEquals(SimCheckStatus.NO_SIM_DETECTED, noSim.status)
    }
}
