package com.journex.safety.utils

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

enum class SimCheckStatus {
    VERIFIED_MATCH,
    MISMATCH,
    NUMBER_HIDDEN_BY_CARRIER,
    NO_SIM_DETECTED,
    PERMISSION_REQUIRED
}

data class SimSlotInfo(
    val slotNumber: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val phoneNumber: String?
)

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

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            arrayOf(
                Manifest.permission.READ_PHONE_NUMBERS,
                Manifest.permission.READ_PHONE_STATE
            )
        } else {
            arrayOf(Manifest.permission.READ_PHONE_STATE)
        }
    }

    fun hasSimReadPermission(context: Context): Boolean {
        return requiredPermissions().all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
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
    fun getActiveSimSlots(context: Context): List<SimSlotInfo> {
        if (!hasSimReadPermission(context)) return emptyList()
        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val telManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

        val activeSubs = try {
            subManager?.activeSubscriptionInfoList.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }

        if (activeSubs.isNotEmpty()) {
            return activeSubs.mapIndexed { idx, info ->
                val rawNum = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && subManager != null) {
                    try {
                        subManager.getPhoneNumber(info.subscriptionId)
                    } catch (_: Exception) {
                        info.number
                    }
                } else {
                    info.number
                }
                val fallbackLine1 = if (rawNum.isNullOrBlank() && idx == 0) {
                    try { telManager?.line1Number } catch (_: Exception) { null }
                } else null
                SimSlotInfo(
                    slotNumber = (info.simSlotIndex + 1).coerceAtLeast(idx + 1),
                    subscriptionId = info.subscriptionId,
                    carrierName = info.carrierName?.toString()?.ifBlank { null } ?: "SIM ${idx + 1}",
                    phoneNumber = rawNum?.takeIf { it.isNotBlank() } ?: fallbackLine1
                )
            }
        }

        val simReadyInSlot = try {
            telManager?.simState == TelephonyManager.SIM_STATE_READY
        } catch (_: Exception) {
            false
        }
        if (!simReadyInSlot) return emptyList()

        val carrier = try {
            telManager?.simOperatorName?.ifBlank { null } ?: "SIM 1"
        } catch (_: Exception) {
            "SIM 1"
        }
        val line1 = try {
            telManager?.line1Number
        } catch (_: Exception) {
            null
        }
        return listOf(SimSlotInfo(slotNumber = 1, subscriptionId = -1, carrierName = carrier, phoneNumber = line1))
    }

    fun verifySelectedSimSlot(enteredPhone: String, slot: SimSlotInfo): SimCheckResult {
        return evaluateSimMatch(
            enteredPhone = enteredPhone,
            simNumbers = listOf(slot.phoneNumber),
            hasActiveSim = true
        )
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
        val telManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

        val activeSubs = try {
            subManager?.activeSubscriptionInfoList.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }

        val simReadyInSlot = try {
            telManager?.simState == TelephonyManager.SIM_STATE_READY
        } catch (_: Exception) {
            false
        }

        val hasActiveSim = activeSubs.isNotEmpty() || simReadyInSlot
        if (!hasActiveSim) {
            return evaluateSimMatch(enteredPhone, emptyList(), hasActiveSim = false)
        }

        val subNumbers = activeSubs.map { info ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && subManager != null) {
                try {
                    subManager.getPhoneNumber(info.subscriptionId)
                } catch (_: Exception) {
                    info.number
                }
            } else {
                info.number
            }
        }
        val line1 = try {
            telManager?.line1Number
        } catch (_: Exception) {
            null
        }

        return evaluateSimMatch(enteredPhone, subNumbers + listOf(line1), hasActiveSim = true)
    }
}
