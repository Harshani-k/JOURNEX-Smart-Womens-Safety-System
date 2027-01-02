package com.journex.safety.data.security

import android.content.Context
import android.content.SharedPreferences

class PrivacyPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("journex_privacy_prefs", Context.MODE_PRIVATE)

    fun isEmergencyOnlyGpsBroadcast(): Boolean =
        prefs.getBoolean(KEY_EMERGENCY_ONLY_GPS, false)

    fun setEmergencyOnlyGpsBroadcast(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EMERGENCY_ONLY_GPS, enabled).apply()
    }

    fun isIncognitoJourneyMode(): Boolean =
        prefs.getBoolean(KEY_INCOGNITO_MODE, false)

    fun setIncognitoJourneyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INCOGNITO_MODE, enabled).apply()
    }

    fun isOfflineSmsFallbackEnabled(): Boolean =
        prefs.getBoolean(KEY_OFFLINE_SMS_FALLBACK, true)

    fun setOfflineSmsFallbackEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OFFLINE_SMS_FALLBACK, enabled).apply()
    }

    fun isAutoCallTier3Enabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_CALL_TIER3, false)

    fun setAutoCallTier3Enabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CALL_TIER3, enabled).apply()
    }

    fun isShakeToSosEnabled(): Boolean =
        prefs.getBoolean(KEY_SHAKE_TO_SOS, false)

    fun setShakeToSosEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHAKE_TO_SOS, enabled).apply()
    }

    fun getDuressPin(): String =
        prefs.getString(KEY_DURESS_PIN, "").orEmpty()

    fun setDuressPin(pin: String) {
        prefs.edit().putString(KEY_DURESS_PIN, pin.trim()).apply()
    }

    companion object {
        private const val KEY_EMERGENCY_ONLY_GPS = "emergency_only_gps_broadcast"
        private const val KEY_INCOGNITO_MODE = "incognito_journey_mode"
        private const val KEY_OFFLINE_SMS_FALLBACK = "offline_sms_fallback"
        private const val KEY_AUTO_CALL_TIER3 = "auto_call_tier3"
        private const val KEY_SHAKE_TO_SOS = "shake_to_sos"
        private const val KEY_DURESS_PIN = "duress_pin"
    }
}
