package com.journex.safety.data.remote.api

import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.SafetyProfileDto
import com.journex.safety.data.remote.model.SafetyProfileRequest
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT

interface JournexProfileApi {

    @GET("api/v1/profile")
    suspend fun getProfile(): Response<ApiResponse<SafetyProfileDto>>

    @POST("api/v1/profile")
    suspend fun createProfile(
        @Body request: SafetyProfileRequest
    ): Response<ApiResponse<SafetyProfileDto>>

    @PUT("api/v1/profile")
    suspend fun updateProfile(
        @Body request: SafetyProfileRequest
    ): Response<ApiResponse<SafetyProfileDto>>
}
