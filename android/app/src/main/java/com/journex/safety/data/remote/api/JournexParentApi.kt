package com.journex.safety.data.remote.api

import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.LinkedUserSummary
import com.journex.safety.data.remote.model.ParentDashboardData
import com.journex.safety.data.remote.model.ParentHistoryResponse
import com.journex.safety.data.remote.model.ParentLinkRequest
import com.journex.safety.data.remote.model.ParentLinkResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface JournexParentApi {

    @GET("api/v1/parent/linked-users")
    suspend fun getLinkedUsers(
        @Header("Authorization") bearerToken: String
    ): Response<ApiResponse<List<LinkedUserSummary>>>

    @POST("api/v1/parent/link")
    suspend fun linkUser(
        @Header("Authorization") bearerToken: String,
        @Body request: ParentLinkRequest
    ): Response<ApiResponse<ParentLinkResponse>>

    @GET("api/v1/parent/dashboard")
    suspend fun getParentDashboard(
        @Header("Authorization") bearerToken: String,
        @Query("user_id") targetUserId: Int? = null
    ): Response<ApiResponse<ParentDashboardData>>

    @GET("api/v1/parent/linked-users/{user_id}/history")
    suspend fun getLinkedUserHistory(
        @Header("Authorization") bearerToken: String,
        @Path("user_id") targetUserId: Int,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 10
    ): Response<ApiResponse<ParentHistoryResponse>>
}
