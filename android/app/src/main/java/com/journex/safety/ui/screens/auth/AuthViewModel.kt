package com.journex.safety.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.repository.AuthRepository
import com.journex.safety.data.repository.AuthResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val authenticatedRole: String? = null,
    val isLoginSuccessful: Boolean = false
)

data class PasswordResetUiState(
    val role: String = "USER",
    val phoneNumber: String = "",
    val resetToken: String? = null,
    val otpSent: Boolean = false,
    val otpVerified: Boolean = false,
    val passwordUpdated: Boolean = false,
    val resendCooldownSeconds: Int = 0,
    val otpExpiresInSeconds: Int = 300,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

object PasswordResetValidator {
    fun normalizeIndianMobile(input: String): String? {
        val cleaned = input.trim().replace(" ", "").replace("-", "")
        val digits = when {
            cleaned.startsWith("+91") -> cleaned.removePrefix("+91")
            cleaned.startsWith("91") && cleaned.length == 12 -> cleaned.removePrefix("91")
            else -> cleaned
        }
        return if (digits.length == 10 && digits.all { it.isDigit() }) "+91$digits" else null
    }

    fun isValidOtp(input: String): Boolean {
        val trimmed = input.trim()
        return trimmed.length == 6 && trimmed.all { it.isDigit() }
    }

    fun validateNewPassword(password: String, confirmPassword: String): String? {
        if (password.isBlank()) {
            return "Please enter a new password."
        }
        if (password.length < 8 || password.length > 64) {
            return "Password must be 8-64 characters and include uppercase, lowercase, number, and special character."
        }
        val hasUpper = password.any { it.isUpperCase() }
        val hasLower = password.any { it.isLowerCase() }
        val hasDigit = password.any { it.isDigit() }
        val hasSpecial = password.any { !it.isLetterOrDigit() && !it.isWhitespace() }
        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            return "Password must be 8-64 characters and include uppercase, lowercase, number, and special character."
        }
        if (password != confirmPassword) {
            return "New password and confirm password do not match."
        }
        return null
    }
}

class AuthViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _passwordResetState = MutableStateFlow(PasswordResetUiState())
    val passwordResetState: StateFlow<PasswordResetUiState> = _passwordResetState.asStateFlow()

    private var cooldownJob: Job? = null

    fun login(identifier: String, pass: String, role: String, onSuccess: (String) -> Unit) {
        if (identifier.isBlank() || pass.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter both Email/Phone and Password.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = authRepository.login(identifier.trim(), pass, role)) {
                is AuthResult.Success -> {
                    val assignedRole = result.data.user.role
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoginSuccessful = true,
                            authenticatedRole = assignedRole,
                            successMessage = "Login successful! Welcome to JOURNEX."
                        )
                    }
                    onSuccess(assignedRole)
                }
                is AuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoginSuccessful = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun register(
        fullName: String,
        email: String,
        phone: String,
        pass: String,
        role: String,
        onSuccess: (String) -> Unit
    ) {
        if (fullName.isBlank() || email.isBlank() || phone.isBlank() || pass.isBlank()) {
            _uiState.update { it.copy(errorMessage = "All registration fields are required.") }
            return
        }
        if (pass.length < 8) {
            _uiState.update {
                it.copy(errorMessage = "Password must contain at least 8 characters, including uppercase, lowercase, number and special character.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = authRepository.register(fullName.trim(), email.trim(), phone.trim(), pass, role)) {
                is AuthResult.Success -> {
                    val assignedRole = result.data.user.role
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoginSuccessful = false, // Do not auto-login; prompt to log in explicitly
                            authenticatedRole = assignedRole,
                            successMessage = "Your account has been created successfully! Please log in."
                        )
                    }
                    onSuccess(assignedRole)
                }
                is AuthResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.logout()
            _uiState.update { AuthUiState() }
            onLoggedOut()
        }
    }

    fun startPasswordResetFlow(role: String) {
        cooldownJob?.cancel()
        _passwordResetState.value = PasswordResetUiState(role = role)
    }

    fun proceedWithSimVerifiedReset(
        phoneInput: String,
        onResetReady: () -> Unit = {}
    ) {
        val normalizedPhone = PasswordResetValidator.normalizeIndianMobile(phoneInput)
        if (normalizedPhone == null) {
            _passwordResetState.update {
                it.copy(errorMessage = "Please enter a valid 10-digit registered mobile number.")
            }
            return
        }

        val currentRole = _passwordResetState.value.role
        viewModelScope.launch {
            _passwordResetState.update {
                it.copy(
                    phoneNumber = normalizedPhone,
                    isLoading = true,
                    errorMessage = null,
                    successMessage = null
                )
            }
            when (val result = authRepository.verifySimForPasswordReset(normalizedPhone, currentRole)) {
                is AuthResult.Success -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            otpVerified = true,
                            resetToken = result.data.resetToken,
                            errorMessage = null,
                            successMessage = "SIM verified on this device. You can now set a new password."
                        )
                    }
                    onResetReady()
                }
                is AuthResult.Error -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            otpVerified = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun requestPasswordResetOtp(
        phoneInput: String,
        onOtpSent: () -> Unit = {}
    ) {
        val normalizedPhone = PasswordResetValidator.normalizeIndianMobile(phoneInput)
        if (normalizedPhone == null) {
            _passwordResetState.update {
                it.copy(errorMessage = "Please enter a valid 10-digit registered mobile number.")
            }
            return
        }

        val currentRole = _passwordResetState.value.role
        viewModelScope.launch {
            _passwordResetState.update {
                it.copy(
                    phoneNumber = normalizedPhone,
                    isLoading = true,
                    errorMessage = null,
                    successMessage = null
                )
            }
            when (val result = authRepository.requestPasswordResetOtp(normalizedPhone, currentRole)) {
                is AuthResult.Success -> {
                    val cooldown = result.data.resendCooldownSeconds.coerceAtLeast(1)
                    _passwordResetState.update {
                        it.copy(
                            phoneNumber = result.data.phoneNumber,
                            otpSent = true,
                            otpVerified = false,
                            passwordUpdated = false,
                            resetToken = null,
                            otpExpiresInSeconds = result.data.expiresInSeconds,
                            resendCooldownSeconds = cooldown,
                            isLoading = false,
                            errorMessage = null,
                            successMessage = "OTP sent to ${result.data.phoneNumber}."
                        )
                    }
                    startResendCooldownTimer(cooldown)
                    onOtpSent()
                }
                is AuthResult.Error -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            otpSent = it.otpSent,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun verifyPasswordResetOtp(
        otpInput: String,
        onVerified: () -> Unit = {}
    ) {
        val trimmedOtp = otpInput.trim()
        if (!PasswordResetValidator.isValidOtp(trimmedOtp)) {
            _passwordResetState.update {
                it.copy(errorMessage = "Please enter the valid 6-digit OTP sent to your mobile.")
            }
            return
        }

        val state = _passwordResetState.value
        val phone = state.phoneNumber
        if (phone.isBlank()) {
            _passwordResetState.update {
                it.copy(errorMessage = "Mobile number session missing. Please request OTP again.")
            }
            return
        }

        viewModelScope.launch {
            _passwordResetState.update {
                it.copy(isLoading = true, errorMessage = null, successMessage = null)
            }
            when (val result = authRepository.verifyPasswordResetOtp(phone, trimmedOtp, state.role)) {
                is AuthResult.Success -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            otpVerified = true,
                            resetToken = result.data.resetToken,
                            errorMessage = null,
                            successMessage = "OTP verified. You can now set a new password."
                        )
                    }
                    onVerified()
                }
                is AuthResult.Error -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            otpVerified = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun resetPasswordWithOtp(
        newPassword: String,
        confirmPassword: String,
        onResetSuccess: () -> Unit = {}
    ) {
        val validationError = PasswordResetValidator.validateNewPassword(newPassword, confirmPassword)
        if (validationError != null) {
            _passwordResetState.update { it.copy(errorMessage = validationError) }
            return
        }

        val state = _passwordResetState.value
        val phone = state.phoneNumber
        val resetToken = state.resetToken
        if (phone.isBlank() || resetToken.isNullOrBlank()) {
            _passwordResetState.update {
                it.copy(errorMessage = "OTP verification required before updating password.")
            }
            return
        }

        viewModelScope.launch {
            _passwordResetState.update {
                it.copy(isLoading = true, errorMessage = null, successMessage = null)
            }
            when (
                val result = authRepository.resetPassword(
                    phoneNumber = phone,
                    resetToken = resetToken,
                    newPassword = newPassword,
                    confirmPassword = confirmPassword,
                    role = state.role
                )
            ) {
                is AuthResult.Success -> {
                    cooldownJob?.cancel()
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            passwordUpdated = true,
                            resetToken = null,
                            otpVerified = false,
                            errorMessage = null,
                            successMessage = "Password reset successful. Please log in with your new password."
                        )
                    }
                    _uiState.update {
                        it.copy(
                            errorMessage = null,
                            successMessage = "Password reset successful! Please log in with your new password."
                        )
                    }
                    onResetSuccess()
                }
                is AuthResult.Error -> {
                    _passwordResetState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    private fun startResendCooldownTimer(seconds: Int) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _passwordResetState.update { it.copy(resendCooldownSeconds = remaining) }
            }
        }
    }

    fun clearPasswordResetMessages() {
        _passwordResetState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    override fun onCleared() {
        cooldownJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun provideFactory(authRepository: AuthRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AuthViewModel(authRepository) as T
                }
            }
    }
}
