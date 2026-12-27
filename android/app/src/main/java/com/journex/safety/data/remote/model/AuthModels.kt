package com.journex.safety.data.remote.model

import com.google.gson.annotations.SerializedName

data class ApiResponse<T>(
    @SerializedName("success") val success: Boolean,
    @SerializedName("message") val message: String?,
    @SerializedName("data") val data: T?,
    @SerializedName("status_code") val statusCode: Int?,
    @SerializedName("errors") val errors: Any? = null
)

data class UserDto(
    @SerializedName("id") val id: Int,
    @SerializedName("full_name") val fullName: String,
    @SerializedName("email") val email: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("role") val role: String = "USER",
    @SerializedName("is_active") val isActive: Boolean = true,
    @SerializedName("created_at") val createdAt: String? = null
)

data class TokensDto(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("token_type") val tokenType: String = "Bearer"
)

data class AuthData(
    @SerializedName("user") val user: UserDto,
    @SerializedName("tokens") val tokens: TokensDto
)

data class LoginRequest(
    @SerializedName("email") val identifier: String,
    @SerializedName("password") val password: String,
    @SerializedName("role") val role: String? = null
)

data class RegisterRequest(
    @SerializedName("full_name") val fullName: String,
    @SerializedName("email") val email: String,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("password") val password: String,
    @SerializedName("role") val role: String = "USER"
)

data class RefreshTokenData(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String = "Bearer"
)

data class RequestOtpRequest(
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("role") val role: String? = null
)

data class RequestOtpData(
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("expires_in_seconds") val expiresInSeconds: Int = 300,
    @SerializedName("resend_cooldown_seconds") val resendCooldownSeconds: Int = 60,
    @SerializedName("provider_message_id") val providerMessageId: String? = null
)

data class VerifyOtpRequest(
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("otp") val otp: String,
    @SerializedName("role") val role: String? = null
)

data class VerifyOtpData(
    @SerializedName("verified") val verified: Boolean,
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("reset_token") val resetToken: String,
    @SerializedName("expires_in_seconds") val expiresInSeconds: Int = 600
)

data class ResetPasswordRequest(
    @SerializedName("phone_number") val phoneNumber: String,
    @SerializedName("reset_token") val resetToken: String,
    @SerializedName("new_password") val newPassword: String,
    @SerializedName("confirm_password") val confirmPassword: String,
    @SerializedName("role") val role: String? = null
)

data class ResetPasswordData(
    @SerializedName("password_updated") val passwordUpdated: Boolean,
    @SerializedName("phone_number") val phoneNumber: String
)
