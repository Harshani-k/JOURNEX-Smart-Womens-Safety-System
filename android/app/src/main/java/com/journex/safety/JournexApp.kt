package com.journex.safety

import android.app.Application
import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.repository.AuthRepository
import com.journex.safety.data.repository.CheckInRepository
import com.journex.safety.data.repository.EmergencyRepository
import com.journex.safety.data.repository.JourneyRepository
import com.journex.safety.data.repository.JournexRepository
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.data.repository.ParentRepository
import com.journex.safety.data.repository.RiskAnalysisRepository
import com.journex.safety.data.repository.SafetyEventRepository
import com.journex.safety.data.security.SessionManager
import com.journex.safety.utils.PermissionUtils
import org.osmdroid.config.Configuration
import java.io.File

class JournexApp : Application() {

    val database by lazy { JournexDatabase.getDatabase(this) }
    val sessionManager by lazy { SessionManager(this) }
    val repository by lazy { JournexRepository(database, sessionManager) }
    val checkInRepository by lazy { CheckInRepository(database) { sessionManager.getAccessToken() } }
    val safetyEventRepository by lazy { SafetyEventRepository(database) { sessionManager.getAccessToken() } }
    val riskAnalysisRepository by lazy { RiskAnalysisRepository(database) }
    val emergencyRepository by lazy { EmergencyRepository(database) }
    val journeyRepository by lazy {
        JourneyRepository(
            database = database,
            sessionManager = sessionManager,
            checkInRepository = checkInRepository,
            safetyEventRepository = safetyEventRepository
        )
    }
    val authRepository by lazy { AuthRepository(sessionManager, database = database) }
    val parentRepository by lazy { ParentRepository(sessionManager) }
    val osmGeocodingRepository by lazy {
        OsmGeocodingRepository(
            isNetworkAvailable = { PermissionUtils.isNetworkConnected(this) },
            googleGeocodingApiKey = BuildConfig.GOOGLE_GEOCODING_API_KEY
        )
    }

    override fun onCreate() {
        super.onCreate()
        RetrofitClient.init(sessionManager)
        Configuration.getInstance().apply {
            userAgentValue = OsmGeocodingRepository.APP_USER_AGENT
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
    }
}
