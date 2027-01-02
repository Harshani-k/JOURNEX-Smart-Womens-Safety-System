package com.journex.safety.data.remote.api

import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.AuthData
import com.journex.safety.data.remote.model.LoginRequest
import com.journex.safety.data.remote.model.RefreshTokenData
import com.journex.safety.data.remote.model.RegisterRequest
import com.journex.safety.data.remote.model.RequestOtpData
import com.journex.safety.data.remote.model.RequestOtpRequest
import com.journex.safety.data.remote.model.ResetPasswordData
import com.journex.safety.data.remote.model.ResetPasswordRequest
import com.journex.safety.data.remote.model.UserDto
import com.journex.safety.data.remote.model.VerifyOtpData
import com.journex.safety.data.remote.model.VerifyOtpRequest
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

interface JournexAuthApi {

    @POST("api/v1/auth/register")
    suspend fun register(
        @Body request: RegisterRequest
    ): Response<ApiResponse<AuthData>>

    @POST("api/v1/auth/login")
    suspend fun login(
        @Body request: LoginRequest
    ): Response<ApiResponse<AuthData>>

    @POST("api/v1/auth/refresh")
    suspend fun refreshToken(
        @Header("Authorization") bearerToken: String
    ): Response<ApiResponse<RefreshTokenData>>

    @GET("api/v1/auth/me")
    suspend fun getCurrentUser(
        @Header("Authorization") bearerToken: String
    ): Response<ApiResponse<UserDto>>

    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Header("Authorization") bearerToken: String
    ): Response<ApiResponse<Unit>>

    @POST("api/v1/auth/forgot-password/sim-verify")
    suspend fun verifySimForPasswordReset(
        @Body request: RequestOtpRequest
    ): Response<ApiResponse<VerifyOtpData>>

    @POST("api/v1/auth/forgot-password/request-otp")
    suspend fun requestPasswordResetOtp(
        @Body request: RequestOtpRequest
    ): Response<ApiResponse<RequestOtpData>>

    @POST("api/v1/auth/forgot-password/verify-otp")
    suspend fun verifyPasswordResetOtp(
        @Body request: VerifyOtpRequest
    ): Response<ApiResponse<VerifyOtpData>>

    @POST("api/v1/auth/forgot-password/reset-password")
    suspend fun resetPassword(
        @Body request: ResetPasswordRequest
    ): Response<ApiResponse<ResetPasswordData>>
}
