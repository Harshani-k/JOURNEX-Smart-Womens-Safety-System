package com.journex.safety.data.remote.api

import com.google.gson.annotations.SerializedName
import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.JourneyCancelRequest
import com.journex.safety.data.remote.model.JourneyCreateRequest
import com.journex.safety.data.remote.model.JourneyDto
import com.journex.safety.data.remote.model.JourneyListResponseData
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface JournexJourneyApi {

    @POST("api/v1/journeys")
    suspend fun createJourney(
        @Body request: JourneyCreateRequest
    ): Response<ApiResponse<JourneyDto>>

    @POST("api/v1/journeys/{journeyId}/start")
    suspend fun startJourney(
        @Path("journeyId") journeyId: Long
    ): Response<ApiResponse<JourneyDto>>

    @GET("api/v1/journeys/active")
    suspend fun getActiveJourney(): Response<ApiResponse<JourneyDto?>>

    @GET("api/v1/journeys/history")
    suspend fun getJourneyHistory(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): Response<ApiResponse<JourneyListResponseData>>

    @POST("api/v1/journeys/{journeyId}/complete")
    suspend fun completeJourney(
        @Path("journeyId") journeyId: Long
    ): Response<ApiResponse<JourneyDto>>

    @POST("api/v1/journeys/{journeyId}/cancel")
    suspend fun cancelJourney(
        @Path("journeyId") journeyId: Long,
        @Body request: JourneyCancelRequest = JourneyCancelRequest()
    ): Response<ApiResponse<JourneyDto>>

    @GET("api/v1/journeys/{id}/share-link")
    suspend fun getShareLink(
        @Path("id") journeyId: Long
    ): Response<ApiResponse<ShareLinkData>>
}

data class ShareLinkData(
    @SerializedName("journey_id") val journeyId: Long,
    @SerializedName("token") val token: String,
    @SerializedName("track_path") val trackPath: String,
    @SerializedName("expires_in_seconds") val expiresInSeconds: Int = 86400,
    @SerializedName("expires_in_hours") val expiresInHours: Int = 24
)
