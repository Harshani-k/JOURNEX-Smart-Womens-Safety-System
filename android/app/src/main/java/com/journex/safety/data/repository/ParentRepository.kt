package com.journex.safety.data.repository

import com.journex.safety.data.remote.RetrofitClient
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.api.JournexParentApi
import com.journex.safety.data.remote.model.LinkedFamilyMemberSection
import com.journex.safety.data.remote.model.LinkedUserSummary
import com.journex.safety.data.remote.model.LocationInfo
import com.journex.safety.data.remote.model.ParentActiveJourneyDto
import com.journex.safety.data.remote.model.ParentAlertDto
import com.journex.safety.data.remote.model.ParentCheckinStatusDto
import com.journex.safety.data.remote.model.ParentDashboardData
import com.journex.safety.data.remote.model.ParentDashboardSections
import com.journex.safety.data.remote.model.ParentDelayStatusDto
import com.journex.safety.data.remote.model.ParentEmergencyStatusDto
import com.journex.safety.data.remote.model.ParentHistoryItem
import com.journex.safety.data.remote.model.ParentHistoryResponse
import com.journex.safety.data.remote.model.ParentJourneyHistorySummary
import com.journex.safety.data.remote.model.ParentJourneyStatusSection
import com.journex.safety.data.remote.model.ParentLatestLocationDto
import com.journex.safety.data.remote.model.ParentLinkRequest
import com.journex.safety.data.remote.model.ParentLinkResponse
import com.journex.safety.data.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ParentRepository(
    private val sessionManager: SessionManager,
    private val parentApi: JournexParentApi = RetrofitClient.parentApi
) {

    suspend fun getParentDashboard(targetUserId: Int? = null): Result<ParentDashboardData> =
        withContext(Dispatchers.IO) {
            val token = sessionManager.getBearerToken()
            if (token == null) {
                return@withContext Result.failure(Exception("Your session has expired. Please log in again."))
            }
            try {
                val response = parentApi.getParentDashboard(token, targetUserId)
                if (response.isSuccessful && response.body()?.success == true && response.body()?.data != null) {
                    Result.success(response.body()!!.data!!)
                } else {
                    val errMsg = parseError(response.errorBody()?.string())
                        ?: response.body()?.message
                        ?: "Unable to load Guardian Dashboard right now."
                    Result.failure(Exception(errMsg))
                }
            } catch (e: Exception) {
                Result.failure(Exception("Unable to connect right now. Please check your network connection."))
            }
        }

    suspend fun linkUser(inviteCode: String): Result<ParentLinkResponse> =
        withContext(Dispatchers.IO) {
            val token = sessionManager.getBearerToken()
            if (token == null) {
                return@withContext Result.failure(Exception("Your session has expired. Please log in again."))
            }
            try {
                val response = parentApi.linkUser(token, ParentLinkRequest(inviteCode))
                if (response.isSuccessful && response.body()?.success == true && response.body()?.data != null) {
                    Result.success(response.body()!!.data!!)
                } else {
                    val errMsg = parseError(response.errorBody()?.string())
                        ?: response.body()?.message
                        ?: "Invalid or expired invitation code."
                    Result.failure(Exception(errMsg))
                }
            } catch (e: Exception) {
                Result.failure(Exception("Unable to connect right now. Please check your network connection."))
            }
        }

    suspend fun getLinkedUsers(): Result<List<LinkedUserSummary>> = withContext(Dispatchers.IO) {
        val token = sessionManager.getBearerToken()
        if (token == null) {
            return@withContext Result.failure(Exception("Your session has expired. Please log in again."))
        }
        try {
            val response = parentApi.getLinkedUsers(token)
            if (response.isSuccessful && response.body()?.success == true) {
                Result.success(response.body()?.data ?: emptyList())
            } else {
                val errMsg = parseError(response.errorBody()?.string())
                    ?: response.body()?.message
                    ?: "Unable to fetch linked family members."
                Result.failure(Exception(errMsg))
            }
        } catch (e: Exception) {
            Result.failure(Exception("Unable to connect right now. Please check your network connection."))
        }
    }

    private fun parseError(rawJson: String?): String? {
        if (rawJson.isNullOrBlank()) return null
        return try {
            JSONObject(rawJson).optString("message").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}
