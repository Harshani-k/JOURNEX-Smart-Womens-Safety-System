package com.journex.safety.data.repository

import com.journex.safety.data.local.JournexDatabase
import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.api.JournexAuthApi
import com.journex.safety.data.remote.model.AuthData
import com.journex.safety.data.remote.model.LoginRequest
import com.journex.safety.data.remote.model.RegisterRequest
import com.journex.safety.data.remote.model.RequestOtpData
import com.journex.safety.data.remote.model.RequestOtpRequest
import com.journex.safety.data.remote.model.ResetPasswordData
import com.journex.safety.data.remote.model.ResetPasswordRequest
import com.journex.safety.data.remote.model.TokensDto
import com.journex.safety.data.remote.model.UserDto
import com.journex.safety.data.remote.model.VerifyOtpData
import com.journex.safety.data.remote.model.VerifyOtpRequest
import com.journex.safety.data.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed class AuthResult<out T> {
    data class Success<out T>(val data: T) : AuthResult<T>()
    data class Error(val message: String, val statusCode: Int? = null) : AuthResult<Nothing>()
}

class AuthRepository(
    private val sessionManager: SessionManager,
    private val authApi: JournexAuthApi = RetrofitClient.authApi,
    private val database: JournexDatabase? = null
) {

    val sessionState = sessionManager.sessionState

    suspend fun login(identifier: String, password: String, role: String): AuthResult<AuthData> =
        withContext(Dispatchers.IO) {
            try {
                val previousUserId = sessionManager.getUserId()
                val response = authApi.login(
                    LoginRequest(
                        identifier = identifier,
                        password = password,
                        role = role
                    )
                )

                if (response.isSuccessful && response.body()?.success == true) {
                    val authData = response.body()?.data
                    if (authData != null && !authData.tokens.accessToken.isNullOrBlank()) {
                        if (previousUserId != 0 && previousUserId != authData.user.id) {
                            clearUserScopedCache()
                        }
                        sessionManager.saveSession(authData.user, authData.tokens)
                        AuthResult.Success(authData)
                    } else {
                        AuthResult.Error(UiMessageMapper.MSG_GENERIC_ERROR)
                    }
                } else {
                    val userFriendlyMsg = com.journex.safety.data.remote.UiMessageMapper.mapHttpError(
                        response.code(),
                        response.errorBody()?.string()
                    )
                    AuthResult.Error(userFriendlyMsg, response.code())
                }
            } catch (e: Exception) {
                // Strictly report network or server failure - NEVER fake authentication success
                val userFriendlyNetworkMsg = com.journex.safety.data.remote.UiMessageMapper.mapThrowableToUserMessage(e)
                AuthResult.Error(userFriendlyNetworkMsg)
            }
        }

    suspend fun register(
        fullName: String,
        email: String,
        phoneNumber: String,
        password: String,
        role: String
    ): AuthResult<AuthData> = withContext(Dispatchers.IO) {
        try {
            val response = authApi.register(
                RegisterRequest(
                    fullName = fullName,
                    email = email,
                    phoneNumber = phoneNumber,
                    password = password,
                    role = role
                )
            )

            if (response.isSuccessful && response.body()?.success == true) {
                val authData = response.body()?.data
                if (authData != null) {
                    // Registration succeeded - return data without auto-session to force explicit login
                    AuthResult.Success(authData)
                } else {
                    AuthResult.Error(UiMessageMapper.MSG_GENERIC_ERROR)
                }
            } else {
                val userFriendlyMsg = com.journex.safety.data.remote.UiMessageMapper.mapHttpError(
                    response.code(),
                    response.errorBody()?.string()
                )
                AuthResult.Error(userFriendlyMsg, response.code())
            }
        } catch (e: Exception) {
            val userFriendlyNetworkMsg = com.journex.safety.data.remote.UiMessageMapper.mapThrowableToUserMessage(e)
            AuthResult.Error(userFriendlyNetworkMsg)
        }
    }

    suspend fun logout(): Boolean = withContext(Dispatchers.IO) {
        val token = sessionManager.getBearerToken()
        if (token != null) {
            try {
                authApi.logout(token)
            } catch (_: Exception) {
                // Graceful ignore network failure on logout
            }
        }
        clearUserScopedCache()
        sessionManager.clearSession()
        true
    }

    suspend fun verifySimForPasswordReset(
        phoneNumber: String,
        role: String? = null
    ): AuthResult<VerifyOtpData> = withContext(Dispatchers.IO) {
        try {
            val response = authApi.verifySimForPasswordReset(
                RequestOtpRequest(phoneNumber = phoneNumber, role = role)
            )
            if (response.isSuccessful && response.body()?.success == true) {
                val payload = response.body()?.data
                if (payload != null) {
                    AuthResult.Success(payload)
                } else {
                    AuthResult.Error(response.body()?.message ?: "Invalid server response during SIM verification.")
                }
            } else {
                val rawErr = response.errorBody()?.string()
                val parsed = parseErrorMessage(rawErr) ?: response.body()?.message
                val exact = parsed ?: "Server error (HTTP ${response.code()}): ${rawErr?.take(120) ?: response.message()}"
                AuthResult.Error(exact)
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Network error while verifying SIM.")
        }
    }

    suspend fun requestPasswordResetOtp(
        phoneNumber: String,
        role: String? = null
    ): AuthResult<RequestOtpData> = withContext(Dispatchers.IO) {
        try {
            val response = authApi.requestPasswordResetOtp(
                RequestOtpRequest(phoneNumber = phoneNumber, role = role)
            )
            if (response.isSuccessful && response.body()?.success == true) {
                val payload = response.body()?.data
                if (payload != null) {
                    AuthResult.Success(payload)
                } else {
                    AuthResult.Error(UiMessageMapper.MSG_GENERIC_ERROR)
                }
            } else {
                val rawErr = response.errorBody()?.string()
                AuthResult.Error(
                    mapPasswordResetHttpError(response.code(), rawErr),
                    response.code()
                )
            }
        } catch (e: Exception) {
            AuthResult.Error(UiMessageMapper.mapThrowableToUserMessage(e))
        }
    }

    suspend fun verifyPasswordResetOtp(
        phoneNumber: String,
        otp: String,
        role: String? = null
    ): AuthResult<VerifyOtpData> = withContext(Dispatchers.IO) {
        try {
            val response = authApi.verifyPasswordResetOtp(
                VerifyOtpRequest(phoneNumber = phoneNumber, otp = otp, role = role)
            )
            if (response.isSuccessful && response.body()?.success == true) {
                val payload = response.body()?.data
                if (payload != null && payload.verified && payload.resetToken.isNotBlank()) {
                    AuthResult.Success(payload)
                } else {
                    AuthResult.Error(UiMessageMapper.MSG_GENERIC_ERROR)
                }
            } else {
                val rawErr = response.errorBody()?.string()
                AuthResult.Error(
                    mapPasswordResetHttpError(response.code(), rawErr),
                    response.code()
                )
            }
        } catch (e: Exception) {
            AuthResult.Error(UiMessageMapper.mapThrowableToUserMessage(e))
        }
    }

    suspend fun resetPassword(
        phoneNumber: String,
        resetToken: String,
        newPassword: String,
        confirmPassword: String,
        role: String? = null
    ): AuthResult<ResetPasswordData> = withContext(Dispatchers.IO) {
        try {
            val response = authApi.resetPassword(
                ResetPasswordRequest(
                    phoneNumber = phoneNumber,
                    resetToken = resetToken,
                    newPassword = newPassword,
                    confirmPassword = confirmPassword,
                    role = role
                )
            )
            if (response.isSuccessful && response.body()?.success == true) {
                val payload = response.body()?.data
                if (payload != null && payload.passwordUpdated) {
                    AuthResult.Success(payload)
                } else {
                    AuthResult.Error(UiMessageMapper.MSG_GENERIC_ERROR)
                }
            } else {
                val rawErr = response.errorBody()?.string()
                AuthResult.Error(
                    mapPasswordResetHttpError(response.code(), rawErr),
                    response.code()
                )
            }
        } catch (e: Exception) {
            AuthResult.Error(UiMessageMapper.mapThrowableToUserMessage(e))
        }
    }

    private fun mapPasswordResetHttpError(statusCode: Int, rawJson: String?): String {
        val serverMsg = parseErrorMessage(rawJson)
        if (!serverMsg.isNullOrBlank() &&
            !serverMsg.contains("Exception", ignoreCase = true) &&
            !serverMsg.contains("Traceback", ignoreCase = true) &&
            !serverMsg.contains("SQL", ignoreCase = true)
        ) {
            return serverMsg
        }
        return UiMessageMapper.mapHttpError(statusCode, rawJson)
    }

    private suspend fun clearUserScopedCache() {
        val db = database ?: return
        try {
            db.safetyProfileDao().clearAll()
            db.contactDao().clearAll()
            db.journeyRecordDao().clearAll()
            db.activeJourneyDao().clearAll()
            db.checkInRecordDao().clearAll()
            db.journeyLocationDao().clearAll()
            db.safetyEventDao().clearAll()
            db.riskAnalysisDao().clearAll()
            db.emergencyAlertDispatchDao().clearAll()
            db.emergencyEventDao().clearAll()
        } catch (_: Exception) {
        }
    }

    private fun parseErrorMessage(rawJson: String?): String? {
        if (rawJson.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(rawJson)
            obj.optString("message").takeIf { it.isNotBlank() }
                ?: obj.optJSONObject("errors")?.optString("description")
        } catch (_: Exception) {
            null
        }
    }
}
