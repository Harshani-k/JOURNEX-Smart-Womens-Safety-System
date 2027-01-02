package com.journex.safety.utils

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

enum class SimCheckStatus {
    VERIFIED_MATCH,
    MISMATCH,
    NUMBER_HIDDEN_BY_CARRIER,
    NO_SIM_DETECTED,
    PERMISSION_REQUIRED
}

data class SimCheckResult(
    val status: SimCheckStatus,
    val message: String,
    val detectedNumbersCount: Int = 0
)

/**
 * Banking-style SIM verification helper for Forgot Password.
 * Verifies that the registered mobile number's SIM card is physically present in this phone.
 */
object SimVerificationHelper {

    fun requiredPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Manifest.permission.READ_PHONE_NUMBERS
        } else {
            Manifest.permission.READ_PHONE_STATE
        }
    }

    fun hasSimReadPermission(context: Context): Boolean {
        val perm = requiredPermission()
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun normalizeLast10Digits(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val digits = raw.filter { it.isDigit() }
        if (digits.length < 10) return null
        return digits.takeLast(10)
    }

    fun evaluateSimMatch(
        enteredPhone: String,
        simNumbers: List<String?>,
        hasActiveSim: Boolean
    ): SimCheckResult {
        if (!hasActiveSim) {
            return SimCheckResult(
                status = SimCheckStatus.NO_SIM_DETECTED,
                message = "No active SIM card detected. Insert your registered SIM card to reset your password."
            )
        }

        val target = normalizeLast10Digits(enteredPhone)
            ?: return SimCheckResult(
                status = SimCheckStatus.MISMATCH,
                message = "Enter a valid 10-digit mobile number."
            )

        val normalizedSims = simNumbers.mapNotNull { normalizeLast10Digits(it) }
        if (normalizedSims.isEmpty()) {
            return SimCheckResult(
                status = SimCheckStatus.NUMBER_HIDDEN_BY_CARRIER,
                message = "Active SIM detected (carrier does not expose SIM number). Proceeding with Gmail OTP verification."
            )
        }

        return if (normalizedSims.any { it == target }) {
            SimCheckResult(
                status = SimCheckStatus.VERIFIED_MATCH,
                message = "SIM card verified on this device.",
                detectedNumbersCount = normalizedSims.size
            )
        } else {
            SimCheckResult(
                status = SimCheckStatus.MISMATCH,
                message = "Registered SIM ($target) is not present on this device. Password reset blocked for security.",
                detectedNumbersCount = normalizedSims.size
            )
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun verifySimOnDevice(context: Context, enteredPhone: String): SimCheckResult {
        if (!hasSimReadPermission(context)) {
            return SimCheckResult(
                status = SimCheckStatus.PERMISSION_REQUIRED,
                message = "Phone number permission is required to verify your SIM card."
            )
        }

        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return SimCheckResult(
                status = SimCheckStatus.NO_SIM_DETECTED,
                message = "Telephony service unavailable on this device."
            )

        val activeSubs = try {
            subManager.activeSubscriptionInfoList.orEmpty()
        } catch (_: SecurityException) {
            return SimCheckResult(
                status = SimCheckStatus.PERMISSION_REQUIRED,
                message = "Permission required to read active SIM cards."
            )
        }

        if (activeSubs.isEmpty()) {
            return evaluateSimMatch(enteredPhone, emptyList(), hasActiveSim = false)
        }

        val simNumbers = activeSubs.map { info ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    subManager.getPhoneNumber(info.subscriptionId)
                } catch (_: Exception) {
                    info.number
                }
            } else {
                info.number
            }
        }

        return evaluateSimMatch(enteredPhone, simNumbers, hasActiveSim = true)
    }
}
