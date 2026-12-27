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

    companion object {
        private const val KEY_EMERGENCY_ONLY_GPS = "emergency_only_gps_broadcast"
        private const val KEY_INCOGNITO_MODE = "incognito_journey_mode"
    }
}
