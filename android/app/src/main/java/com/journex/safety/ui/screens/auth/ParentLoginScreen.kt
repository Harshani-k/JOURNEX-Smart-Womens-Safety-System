package com.journex.safety.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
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
import com.journex.safety.ui.components.AppTextField
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer

@Composable
fun ParentLoginScreen(
    viewModel: AuthViewModel,
    onNavigateBack: () -> Unit,
    onLoginSuccess: () -> Unit,
    onNavigateToRegister: () -> Unit,
    onNavigateToInvitationActivation: () -> Unit = {},
    onNavigateToForgotPassword: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var identifier by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    var identifierError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    val emailRegex = remember { Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$") }
    val phoneRegex = remember { Regex("^\\+?[0-9]{10,15}$") }

    LaunchedEffect(uiState.errorMessage, uiState.successMessage) {
        (uiState.errorMessage ?: uiState.successMessage)?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    fun validateAndSubmit() {
        focusManager.clearFocus()
        var hasError = false

        val cleanId = identifier.trim()
        if (cleanId.isEmpty()) {
            identifierError = "Please enter your email address or mobile number."
            hasError = true
        } else if (cleanId.contains("@") && !emailRegex.matches(cleanId)) {
            identifierError = "Please enter a valid email address."
            hasError = true
        } else if (!cleanId.contains("@") && !phoneRegex.matches(cleanId.replace(" ", "").replace("-", ""))) {
            identifierError = "Please enter a valid mobile number."
            hasError = true
        } else {
            identifierError = null
        }

        if (password.isEmpty()) {
            passwordError = "Please enter your password."
            hasError = true
        } else {
            passwordError = null
        }

        if (!hasError && !uiState.isLoading) {
            viewModel.login(cleanId, password, "PARENT") {
                onLoginSuccess()
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Parent & Guardian Login",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // Guardian Badge & Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(GuardianTealContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FamilyRestroom,
                        contentDescription = "Guardian Icon",
                        tint = GuardianTeal,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Guardian Access",
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Stay informed about your loved one's journey & safety alerts",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }

            // Top Server Error Banner if any
            if (uiState.errorMessage != null) {
                AppCard(
                    containerColor = EmergencyRedContainer.copy(alpha = 0.5f),
                    borderColor = EmergencyRed.copy(alpha = 0.4f),
                    internalPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Error",
                            tint = EmergencyRed,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = uiState.errorMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = EmergencyRed,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }
            }

            // Form Card with Guardian Teal Accent
            AppCard(
                internalPadding = 20.dp,
                borderColor = GuardianTeal.copy(alpha = 0.35f)
            ) {
                AppTextField(
                    value = identifier,
                    onValueChange = {
                        identifier = it
                        if (identifierError != null) identifierError = null
                    },
                    label = "Email or Phone Number",
                    leadingIcon = Icons.Default.Email,
                    errorMessage = identifierError,
                    focusedBorderColor = GuardianTeal,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    )
                )

                Spacer(modifier = Modifier.height(16.dp))

                AppPasswordField(
                    value = password,
                    onValueChange = {
                        password = it
                        if (passwordError != null) passwordError = null
                    },
                    label = "Password",
                    leadingIcon = Icons.Default.Lock,
                    errorMessage = passwordError,
                    passwordVisible = passwordVisible,
                    onTogglePasswordVisibility = { passwordVisible = !passwordVisible },
                    focusedBorderColor = GuardianTeal,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { validateAndSubmit() }
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onNavigateToForgotPassword,
                        modifier = Modifier.defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                    ) {
                        Text(
                            text = "Forgot Password?",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            color = GuardianTeal,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                PrimaryButton(
                    text = if (uiState.isLoading) "Authenticating..." else "Sign In as Guardian",
                    containerColor = GuardianTeal,
                    isLoading = uiState.isLoading,
                    enabled = !uiState.isLoading,
                    onClick = { validateAndSubmit() }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Have an Invitation Code Card
            AppCard(
                internalPadding = 16.dp,
                containerColor = GuardianTealContainer.copy(alpha = 0.45f),
                borderColor = GuardianTeal.copy(alpha = 0.3f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Have an Invitation Code?",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            fontWeight = FontWeight.Bold,
                            color = GuardianTeal
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Create an account or activate guardian linking",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = onNavigateToInvitationActivation,
                        modifier = Modifier.defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                    ) {
                        Text(
                            text = "Activate",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = GuardianTeal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Register Redirect
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "New Guardian?",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onNavigateToRegister,
                    modifier = Modifier.defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                ) {
                    Text(
                        text = "Register as Guardian",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                        fontWeight = FontWeight.Bold,
                        color = GuardianTeal
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
