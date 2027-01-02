package com.journex.safety.utils

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import java.util.Locale

object SmsAndCallHelper {

    fun hasSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCallPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildEmergencySmsBody(
        userName: String,
        triggerType: String,
        latitude: Double?,
        longitude: Double?,
        trackingUrl: String? = null
    ): String {
        val safeName = userName.ifBlank { "Traveler" }
        val locPart = if (latitude != null && longitude != null) {
            String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", latitude, longitude)
        } else {
            "Location unavailable"
        }
        val trackPart = if (!trackingUrl.isNullOrBlank()) " Live Track: $trackingUrl" else ""
        return "JOURNEX SOS ($triggerType): $safeName needs help! Loc: $locPart$trackPart"
    }

    /**
     * Sends zero-cost cellular SMS directly via the device's SIM card when offline
     * or when server SMS is unavailable. Returns the number of contacts messaged.
     */
    @Suppress("DEPRECATION")
    fun sendOfflineEmergencySms(
        context: Context,
        phoneNumbers: List<String>,
        message: String
    ): Int {
        if (!hasSmsPermission(context) || phoneNumbers.isEmpty()) return 0
        val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        } ?: return 0

        var sentCount = 0
        for (rawPhone in phoneNumbers.distinct()) {
            val phone = rawPhone.trim()
            if (phone.isBlank()) continue
            try {
                val parts = smsManager.divideMessage(message)
                if (parts.size > 1) {
                    smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(phone, null, message, null, null)
                }
                sentCount += 1
            } catch (_: Exception) {
                // Continue sending to remaining guardians
            }
        }
        return sentCount
    }

    /**
     * Places an automatic call (ACTION_CALL) when CALL_PHONE is granted,
     * falling back safely to ACTION_DIAL otherwise.
     */
    fun placeEmergencyCall(context: Context, phoneNumber: String): Boolean {
        val clean = phoneNumber.trim()
        if (clean.isBlank()) return false
        return try {
            val action = if (hasCallPermission(context)) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val intent = Intent(action, Uri.parse("tel:$clean")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
