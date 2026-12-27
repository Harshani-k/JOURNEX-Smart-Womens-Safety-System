package com.journex.safety.utils

import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

data class OemBackgroundGuidance(
    val manufacturerLabel: String,
    val settingsPathHint: String,
    val explanation: String
)

/**
 * Cross-device compatibility helpers for broad Android support (Samsung, Vivo, Oppo, OnePlus,
 * Xiaomi/Redmi/POCO, Motorola, Realme, Google Pixel, and standard AOSP devices).
 *
 * Also centralizes strict production HTTPS URL validation to guarantee laptop independence.
 */
object DeviceCompatibilityHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Opens the system Battery Optimization settings list safely across OEM skins,
     * falling back to App Details Settings if the manufacturer removed the shortcut.
     */
    fun openBatteryOptimizationSettings(context: Context) {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            if (batteryIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(batteryIntent)
                return
            }
        } catch (_: Exception) {
            // Fall through to App Details Settings
        }
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(appDetails)
    }

    fun hasGpsHardware(context: Context): Boolean {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            lm?.allProviders?.contains(LocationManager.GPS_PROVIDER) == true
        } catch (_: Exception) {
            false
        }
    }

    fun hasNetworkLocationProvider(context: Context): Boolean {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            lm?.allProviders?.contains(LocationManager.NETWORK_PROVIDER) == true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns concise manual battery-setting instructions tailored to the device manufacturer.
     * Never assumes every OEM treats foreground location services identically under Doze mode.
     */
    fun oemBackgroundGuidance(manufacturer: String = Build.MANUFACTURER.orEmpty()): OemBackgroundGuidance {
        val m = manufacturer.trim().lowercase(Locale.ROOT)
        return when {
            m.contains("samsung") -> OemBackgroundGuidance(
                manufacturerLabel = "Samsung",
                settingsPathHint = "Settings → Apps → JOURNEX → Battery → Unrestricted",
                explanation = "Samsung One UI may put apps to sleep automatically. Set battery usage to Unrestricted to keep active journey GPS tracking running."
            )
            m.contains("vivo") || m.contains("iqoo") -> OemBackgroundGuidance(
                manufacturerLabel = "Vivo / iQOO",
                settingsPathHint = "Settings → Apps → JOURNEX → Battery → High background power consumption",
                explanation = "Vivo FuntouchOS / OriginOS may stop background GPS after screen lock unless high background power is allowed."
            )
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> OemBackgroundGuidance(
                manufacturerLabel = "Xiaomi / Redmi / POCO",
                settingsPathHint = "Settings → Apps → Manage apps → JOURNEX → Battery saver → No restrictions (+ Autostart)",
                explanation = "Xiaomi MIUI / HyperOS aggressively closes background services. Set Battery saver to No restrictions and enable Autostart if shown."
            )
            m.contains("oppo") || m.contains("realme") -> OemBackgroundGuidance(
                manufacturerLabel = if (m.contains("realme")) "Realme" else "Oppo",
                settingsPathHint = "Settings → Apps → App management → JOURNEX → Battery usage → Allow background activity",
                explanation = "ColorOS / Realme UI may restrict GPS tracking when idle. Enable Allow background activity (and Allow auto-launch if listed)."
            )
            m.contains("oneplus") -> OemBackgroundGuidance(
                manufacturerLabel = "OnePlus",
                settingsPathHint = "Settings → Apps → App management → JOURNEX → Battery usage → Allow background activity",
                explanation = "OxygenOS may optimize background services during Doze mode. Set Battery optimization to Don't optimize / Allow background activity."
            )
            m.contains("motorola") -> OemBackgroundGuidance(
                manufacturerLabel = "Motorola",
                settingsPathHint = "Settings → Apps → JOURNEX → App battery usage → Unrestricted",
                explanation = "Set App battery usage to Unrestricted so Android Doze does not pause active journey monitoring."
            )
            m.contains("google") -> OemBackgroundGuidance(
                manufacturerLabel = "Google Pixel",
                settingsPathHint = "Settings → Apps → JOURNEX → App battery usage → Unrestricted",
                explanation = "Allow Unrestricted battery usage so Doze mode does not delay safety check-ins or GPS tracking during long trips."
            )
            else -> OemBackgroundGuidance(
                manufacturerLabel = manufacturer.ifBlank { "Android" },
                settingsPathHint = "Settings → Apps → JOURNEX → Battery → Unrestricted",
                explanation = "Some Android phones restrict background GPS during Doze mode. Allow unrestricted battery usage for reliable journey monitoring."
            )
        }
    }

    /**
     * Validates that a production/release backend URL is strictly HTTPS and completely
     * independent of USB/ADB reverse, localhost, Android emulator, or private laptop LAN IPs.
     * Returns `null` when valid, or an explanatory error message when invalid.
     */
    fun validateProductionBaseUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return "Release BASE_URL must not be empty."
        }
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            return "Release builds must use HTTPS (found: $trimmed)."
        }
        val host = try {
            Uri.parse(trimmed).host?.lowercase(Locale.ROOT)
                ?: java.net.URI(trimmed).host?.lowercase(Locale.ROOT)
                .orEmpty()
        } catch (_: Exception) {
            // Pure JVM unit test fallback where android.net.Uri is stubbed
            try {
                java.net.URI(trimmed).host?.lowercase(Locale.ROOT).orEmpty()
            } catch (_: Exception) {
                ""
            }
        }
        if (host.isBlank()) {
            return "Release BASE_URL has an invalid host: $trimmed"
        }
        if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1" || host == "[::1]") {
            return "Release builds cannot depend on localhost or emulator loopback ($host)."
        }
        if (isPrivateIpv4(host)) {
            return "Release builds cannot use a private LAN/laptop IP address ($host)."
        }
        return null
    }

    private fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets[0] to octets[1]
        return a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }
}
