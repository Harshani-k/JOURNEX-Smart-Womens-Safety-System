package com.journex.safety.data.remote

import com.journex.safety.BuildConfig
import com.journex.safety.data.remote.api.JournexAuthApi
import com.journex.safety.data.remote.api.JournexCheckInApi
import com.journex.safety.data.remote.api.JournexContactsApi
import com.journex.safety.data.remote.api.JournexEmergencyApi
import com.journex.safety.data.remote.api.JournexJourneyApi
import com.journex.safety.data.remote.api.JournexLocationApi
import com.journex.safety.data.remote.api.JournexParentApi
import com.journex.safety.data.remote.api.JournexProfileApi
import com.journex.safety.data.remote.api.JournexRiskApi
import com.journex.safety.data.remote.api.JournexSafetyEventApi
import com.journex.safety.data.security.SessionManager
import com.journex.safety.utils.DeviceCompatibilityHelper
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {

    @Volatile
    private var sessionManager: SessionManager? = null

    private val refreshLock = Any()

    fun init(manager: SessionManager) {
        sessionManager = manager
    }

    /**
     * Environment-aware Base API URL resolved via Android BuildConfig.
     * In release builds, enforces strict HTTPS and forbids localhost, 127.0.0.1, emulator 10.0.2.2,
     * and private LAN/laptop IPv4 addresses so installed apps are fully laptop-independent.
     */
    val BASE_URL: String = run {
        val configuredUrl = BuildConfig.BASE_URL
        if (BuildConfig.IS_PRODUCTION) {
            val validationError = DeviceCompatibilityHelper.validateProductionBaseUrl(configuredUrl)
            check(validationError == null) {
                "JOURNEX Security Policy: $validationError"
            }
        }
        if (!configuredUrl.endsWith("/")) "$configuredUrl/" else configuredUrl
    }

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        // Log basic network metadata in debug; suppress in release to guarantee privacy
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
    }

    private val authInterceptor = Interceptor { chain ->
        val original = chain.request()
        val path = original.url.encodedPath
        val isPublicAuth = path.endsWith("/auth/login") ||
            path.endsWith("/auth/register") ||
            path.endsWith("/auth/refresh") ||
            path.contains("/auth/forgot-password/") ||
            path.endsWith("/health")

        val hasAuthHeader = original.header("Authorization") != null
        val bearer = if (!isPublicAuth && !hasAuthHeader) sessionManager?.getBearerToken() else null

        val request = if (bearer != null) {
            original.newBuilder()
                .header("Authorization", bearer)
                .build()
        } else {
            original
        }
        chain.proceed(request)
    }

    private val refreshClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val tokenAuthenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            val manager = sessionManager ?: return null
            val path = response.request.url.encodedPath
            if (path.endsWith("/auth/login") ||
                path.endsWith("/auth/register") ||
                path.endsWith("/auth/refresh") ||
                path.contains("/auth/forgot-password/") ||
                path.endsWith("/auth/logout")
            ) {
                return null
            }

            if (response.request.header("X-Retry-Auth") != null) {
                return null
            }

            val refreshToken = manager.getRefreshToken() ?: run {
                manager.clearSession()
                return null
            }

            synchronized(refreshLock) {
                val currentAccess = manager.getAccessToken()
                val reqAuth = response.request.header("Authorization")
                if (!currentAccess.isNullOrBlank() && reqAuth != null && reqAuth != "Bearer $currentAccess") {
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer $currentAccess")
                        .header("X-Retry-Auth", "1")
                        .build()
                }

                return try {
                    val refreshReq = Request.Builder()
                        .url("${BASE_URL}api/v1/auth/refresh")
                        .post("".toRequestBody(null))
                        .header("Authorization", "Bearer $refreshToken")
                        .build()

                    refreshClient.newCall(refreshReq).execute().use { refreshResp ->
                        if (refreshResp.isSuccessful) {
                            val bodyStr = refreshResp.body?.string().orEmpty()
                            val json = JSONObject(bodyStr)
                            val newAccess = json.optJSONObject("data")?.optString("access_token")
                            if (!newAccess.isNullOrBlank()) {
                                if (manager.updateAccessToken(newAccess)) {
                                    response.request.newBuilder()
                                        .header("Authorization", "Bearer $newAccess")
                                        .header("X-Retry-Auth", "1")
                                        .build()
                                } else {
                                    null
                                }
                            } else {
                                manager.clearSession()
                                null
                            }
                        } else if (refreshResp.code == 401 || refreshResp.code == 403) {
                            manager.clearSession()
                            null
                        } else {
                            // Transient server error (e.g. 500/502/503): preserve session during active journey/SOS
                            null
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(authInterceptor)
        .authenticator(tokenAuthenticator)
        .addInterceptor(loggingInterceptor)
        .build()

    internal val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val locationApi: JournexLocationApi by lazy {
        retrofit.create(JournexLocationApi::class.java)
    }

    val checkInApi: JournexCheckInApi by lazy {
        retrofit.create(JournexCheckInApi::class.java)
    }

    val safetyEventApi: JournexSafetyEventApi by lazy {
        retrofit.create(JournexSafetyEventApi::class.java)
    }

    val riskApi: JournexRiskApi by lazy {
        retrofit.create(JournexRiskApi::class.java)
    }

    val emergencyApi: JournexEmergencyApi by lazy {
        retrofit.create(JournexEmergencyApi::class.java)
    }

    val authApi: JournexAuthApi by lazy {
        retrofit.create(JournexAuthApi::class.java)
    }

    val parentApi: JournexParentApi by lazy {
        retrofit.create(JournexParentApi::class.java)
    }

    val profileApi: JournexProfileApi by lazy {
        retrofit.create(JournexProfileApi::class.java)
    }

    val contactsApi: JournexContactsApi by lazy {
        retrofit.create(JournexContactsApi::class.java)
    }

    val journeyApi: JournexJourneyApi by lazy {
        retrofit.create(JournexJourneyApi::class.java)
    }
}
