package com.journex.safety.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppPasswordField
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurplePrimary

@Composable
fun ResetPasswordScreen(
    viewModel: AuthViewModel,
    onNavigateBackToForgotPassword: () -> Unit,
    onPasswordResetSuccess: (role: String) -> Unit
) {
    val resetState by viewModel.passwordResetState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var newPasswordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val isParent = resetState.role.equals("PARENT", ignoreCase = true)
    val accentColor = if (isParent) GuardianTeal else PurplePrimary
    val accentContainer = if (isParent) GuardianTealContainer else LavenderSurface

    LaunchedEffect(resetState.errorMessage) {
        resetState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    fun submitNewPassword() {
        focusManager.clearFocus()
        viewModel.clearPasswordResetMessages()
        val validationError = PasswordResetValidator.validateNewPassword(newPassword, confirmPassword)
        if (validationError != null) {
            localError = validationError
            return
        }
        localError = null
        viewModel.resetPasswordWithOtp(
            newPassword = newPassword,
            confirmPassword = confirmPassword,
            onResetSuccess = { onPasswordResetSuccess(resetState.role) }
        )
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Reset Password",
                canNavigateBack = true,
                onNavigateBack = onNavigateBackToForgotPassword
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            if (!resetState.otpVerified || resetState.resetToken.isNullOrBlank()) {
                AppCard(
                    containerColor = EmergencyRedContainer,
                    borderColor = EmergencyRed.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "OTP Verification Required",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = EmergencyRed
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Please verify the 6-digit OTP sent to your registered mobile number before setting a new password.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    PrimaryButton(
                        text = "Verify Mobile OTP",
                        containerColor = accentColor,
                        onClick = onNavigateBackToForgotPassword
                    )
                }
                return@Column
            }

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(accentContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.LockReset,
                    contentDescription = "Set New Password",
                    tint = accentColor,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Create New Password",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Set a strong new password. All existing active sessions will be signed out for your security.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            val displayedError = localError ?: resetState.errorMessage
            if (displayedError != null) {
                AppCard(
                    containerColor = EmergencyRedContainer,
                    borderColor = EmergencyRed.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "Error",
                            tint = EmergencyRed,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                        Text(
                            text = displayedError,
                            style = MaterialTheme.typography.bodySmall,
                            color = EmergencyRed,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            AppCard(modifier = Modifier.fillMaxWidth()) {
                AppPasswordField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        localError = null
                        if (resetState.errorMessage != null) viewModel.clearPasswordResetMessages()
                    },
                    label = "New Password",
                    leadingIcon = Icons.Filled.Lock,
                    passwordVisible = newPasswordVisible,
                    onTogglePasswordVisibility = { newPasswordVisible = !newPasswordVisible },
                    enabled = !resetState.isLoading,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                AppPasswordField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        localError = null
                        if (resetState.errorMessage != null) viewModel.clearPasswordResetMessages()
                    },
                    label = "Confirm New Password",
                    leadingIcon = Icons.Filled.Lock,
                    passwordVisible = confirmPasswordVisible,
                    onTogglePasswordVisibility = { confirmPasswordVisible = !confirmPasswordVisible },
                    enabled = !resetState.isLoading,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitNewPassword() }
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Must be 8–64 characters and include uppercase, lowercase, number, and special character.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(20.dp))

                PrimaryButton(
                    text = if (resetState.isLoading) "Updating Password..." else "Update Password",
                    containerColor = accentColor,
                    isLoading = resetState.isLoading,
                    enabled = !resetState.isLoading,
                    onClick = { submitNewPassword() }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
