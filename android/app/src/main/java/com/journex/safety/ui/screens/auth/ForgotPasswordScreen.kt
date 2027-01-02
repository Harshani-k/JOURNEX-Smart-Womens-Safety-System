package com.journex.safety.ui.screens.auth

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sms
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
import androidx.compose.ui.platform.LocalContext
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
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurplePrimary
import com.journex.safety.utils.SimCheckStatus
import com.journex.safety.utils.SimVerificationHelper
import kotlinx.coroutines.launch

@Composable
fun ForgotPasswordScreen(
    viewModel: AuthViewModel,
    onNavigateBack: () -> Unit,
    onOtpSent: () -> Unit,
    onSimVerifiedDirectReset: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val resetState by viewModel.passwordResetState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var phoneInput by remember {
        mutableStateOf(resetState.phoneNumber.removePrefix("+91"))
    }
    var phoneError by remember { mutableStateOf<String?>(null) }

    val isParent = resetState.role.equals("PARENT", ignoreCase = true)
    val accentColor = if (isParent) GuardianTeal else PurplePrimary
    val accentContainer = if (isParent) GuardianTealContainer else LavenderSurface

    LaunchedEffect(resetState.errorMessage) {
        resetState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    fun proceedWithSimCheck() {
        val normalized = PasswordResetValidator.normalizeIndianMobile(phoneInput)
        if (normalized == null) {
            phoneError = "Enter a valid 10-digit registered mobile number."
            return
        }
        val simResult = SimVerificationHelper.verifySimOnDevice(context, normalized)
        when (simResult.status) {
            SimCheckStatus.VERIFIED_MATCH -> {
                phoneError = null
                viewModel.proceedWithSimVerifiedReset(
                    phoneInput = phoneInput,
                    onResetReady = onSimVerifiedDirectReset
                )
            }
            SimCheckStatus.NUMBER_HIDDEN_BY_CARRIER -> {
                phoneError = null
                scope.launch { snackbarHostState.showSnackbar(simResult.message) }
                viewModel.requestPasswordResetOtp(phoneInput = phoneInput, onOtpSent = onOtpSent)
            }
            SimCheckStatus.MISMATCH, SimCheckStatus.NO_SIM_DETECTED, SimCheckStatus.PERMISSION_REQUIRED -> {
                phoneError = simResult.message
            }
        }
    }

    val simPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            proceedWithSimCheck()
        } else {
            phoneError = "Phone permission is required to verify your SIM card on this device."
        }
    }

    fun submitMobile() {
        focusManager.clearFocus()
        viewModel.clearPasswordResetMessages()
        val normalized = PasswordResetValidator.normalizeIndianMobile(phoneInput)
        if (normalized == null) {
            phoneError = "Enter a valid 10-digit registered mobile number."
            return
        }
        if (!SimVerificationHelper.hasSimReadPermission(context)) {
            simPermLauncher.launch(SimVerificationHelper.requiredPermission())
            return
        }
        proceedWithSimCheck()
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Forgot Password",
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
                    imageVector = Icons.Filled.Sms,
                    contentDescription = "Password Recovery",
                    tint = accentColor,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (isParent) "Reset Guardian Password" else "Reset Account Password",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Enter your registered 10-digit mobile number to receive a 6-digit SMS verification OTP.",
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
                    value = phoneInput,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() || it == '+' }.take(13)
                        phoneInput = cleaned
                        phoneError = null
                        if (resetState.errorMessage != null) {
                            viewModel.clearPasswordResetMessages()
                        }
                    },
                    label = "Registered 10-Digit Mobile Number",
                    leadingIcon = Icons.Filled.PhoneAndroid,
                    errorMessage = phoneError,
                    enabled = !resetState.isLoading,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitMobile() }
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "An SMS OTP will be dispatched via our verified SMS provider and expires in 5 minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(20.dp))

                PrimaryButton(
                    text = if (resetState.isLoading) "Sending OTP..." else "Send Verification OTP",
                    containerColor = accentColor,
                    isLoading = resetState.isLoading,
                    enabled = !resetState.isLoading,
                    onClick = { submitMobile() }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
