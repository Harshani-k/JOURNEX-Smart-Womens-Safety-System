package com.journex.safety.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTextField
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderBorder
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurplePrimary

@Composable
fun VerifyOtpScreen(
    viewModel: AuthViewModel,
    onNavigateBack: () -> Unit,
    onOtpVerified: () -> Unit
) {
    val resetState by viewModel.passwordResetState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var otpInput by remember { mutableStateOf("") }
    var otpError by remember { mutableStateOf<String?>(null) }

    val isParent = resetState.role.equals("PARENT", ignoreCase = true)
    val accentColor = if (isParent) GuardianTeal else PurplePrimary
    val accentContainer = if (isParent) GuardianTealContainer else LavenderSurface

    LaunchedEffect(resetState.errorMessage, resetState.successMessage) {
        (resetState.errorMessage ?: resetState.successMessage)?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    fun submitOtp() {
        focusManager.clearFocus()
        viewModel.clearPasswordResetMessages()
        if (!PasswordResetValidator.isValidOtp(otpInput)) {
            otpError = "Enter the 6-digit numeric OTP."
            return
        }
        otpError = null
        viewModel.verifyPasswordResetOtp(otpInput = otpInput, onVerified = onOtpVerified)
    }

    val maskedPhone = remember(resetState.phoneNumber) {
        val raw = resetState.phoneNumber
        if (raw.length >= 7) "${raw.take(4)}••••${raw.takeLast(4)}" else raw
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "OTP Verification",
                canNavigateBack = true,
                onNavigateBack = {
                    viewModel.clearPasswordResetMessages()
                    onNavigateBack()
                }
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

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(accentContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.MarkEmailRead,
                    contentDescription = "OTP Sent",
                    tint = accentColor,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Enter 6-Digit OTP",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Enter the verification code sent to $maskedPhone. The code expires in 5 minutes.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (resetState.errorMessage != null) {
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
                            text = resetState.errorMessage ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmergencyRed,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            AppCard(modifier = Modifier.fillMaxWidth()) {
                AppTextField(
                    value = otpInput,
                    onValueChange = { raw ->
                        otpInput = raw.filter { it.isDigit() }.take(6)
                        otpError = null
                        if (resetState.errorMessage != null) {
                            viewModel.clearPasswordResetMessages()
                        }
                    },
                    label = "6-Digit Verification OTP",
                    leadingIcon = Icons.Filled.Pin,
                    errorMessage = otpError,
                    enabled = !resetState.isLoading,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitOtp() }
                    )
                )

                Spacer(modifier = Modifier.height(20.dp))

                PrimaryButton(
                    text = if (resetState.isLoading) "Verifying OTP..." else "Verify OTP",
                    containerColor = accentColor,
                    isLoading = resetState.isLoading,
                    enabled = !resetState.isLoading,
                    onClick = { submitOtp() }
                )

                Spacer(modifier = Modifier.height(12.dp))

                val cooldown = resetState.resendCooldownSeconds
                SecondaryButton(
                    text = if (cooldown > 0) "Resend OTP in ${cooldown}s" else "Resend OTP",
                    enabled = cooldown == 0 && !resetState.isLoading,
                    contentColor = accentColor,
                    borderColor = if (isParent) GuardianTeal.copy(alpha = 0.5f) else LavenderBorder,
                    onClick = {
                        viewModel.clearPasswordResetMessages()
                        viewModel.requestPasswordResetOtp(resetState.phoneNumber)
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(
                onClick = {
                    viewModel.clearPasswordResetMessages()
                    onNavigateBack()
                },
                modifier = Modifier.defaultMinSize(minHeight = AppDimens.MinTouchTarget)
            ) {
                Text(
                    text = "Use a different mobile number",
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
