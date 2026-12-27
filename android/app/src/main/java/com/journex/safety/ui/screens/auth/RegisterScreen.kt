package com.journex.safety.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import com.journex.safety.ui.theme.PurplePrimary

@Composable
fun RegisterScreen(
    viewModel: AuthViewModel,
    initialRole: String = "USER",
    onNavigateBack: () -> Unit,
    onRegisterSuccess: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var selectedRole by remember { mutableStateOf(initialRole) }

    var nameError by remember { mutableStateOf<String?>(null) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var confirmPasswordError by remember { mutableStateOf<String?>(null) }

    val emailRegex = remember { Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$") }
    val specialChars = "!@#$%^&*(),.?\":{}|<>~`_+-=[]\\;'/"

    val accentColor = if (selectedRole == "PARENT") GuardianTeal else PurplePrimary

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
        }
    }

    fun validateAndSubmit() {
        focusManager.clearFocus()
        var hasError = false

        // Full Name Validation
        val cleanName = fullName.trim()
        if (cleanName.length < 2 || cleanName.length > 60 || cleanName.replace(" ", "").all { it.isDigit() }) {
            nameError = "Please enter a valid full name."
            hasError = true
        } else {
            nameError = null
        }

        // Email Validation
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) {
            emailError = "Email address is required."
            hasError = true
        } else if (!emailRegex.matches(cleanEmail) || cleanEmail.length > 254) {
            emailError = "Please enter a valid email address."
            hasError = true
        } else {
            emailError = null
        }

        // Mobile Number Validation
        val rawPhone = phone.trim().replace(" ", "").replace("-", "")
        val digits = if (rawPhone.startsWith("+91")) rawPhone.substring(3)
        else if (rawPhone.startsWith("+")) rawPhone.substring(1)
        else rawPhone

        if (rawPhone.isEmpty()) {
            phoneError = "Mobile number is required."
            hasError = true
        } else if (digits.length != 10 || !digits.all { it.isDigit() }) {
            phoneError = "Please enter a valid 10-digit mobile number."
            hasError = true
        } else {
            phoneError = null
        }

        // Password Validation
        if (password.isEmpty()) {
            passwordError = "Please create a password."
            hasError = true
        } else if (password.length < 8 || password.length > 64 ||
            !password.any { it.isUpperCase() } ||
            !password.any { it.isLowerCase() } ||
            !password.any { it.isDigit() } ||
            !password.any { specialChars.contains(it) }
        ) {
            passwordError = "Password must contain at least 8 characters, including uppercase, lowercase, number and special character."
            hasError = true
        } else {
            passwordError = null
        }

        // Confirm Password Validation
        if (confirmPassword.isEmpty()) {
            confirmPasswordError = "Please confirm your password."
            hasError = true
        } else if (confirmPassword != password) {
            confirmPasswordError = "Passwords do not match. Please try again."
            hasError = true
        } else {
            confirmPasswordError = null
        }

        if (!hasError && !uiState.isLoading) {
            val formattedPhone = "+91$digits"
            viewModel.register(cleanName, cleanEmail, formattedPhone, password, selectedRole) {
                onRegisterSuccess(selectedRole)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Create Account",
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
            Text(
                text = "Join JOURNEX",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Select account role and configure personal safety protections",
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Role Selector Toggle Pills (min 48dp height)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // User Role Toggle
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selectedRole == "USER") PurplePrimary else Color.Transparent)
                        .clickable { selectedRole = "USER" }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = if (selectedRole == "USER") Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "User (Traveler)",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = if (selectedRole == "USER") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Parent Role Toggle
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selectedRole == "PARENT") GuardianTeal else Color.Transparent)
                        .clickable { selectedRole = "PARENT" }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FamilyRestroom,
                            contentDescription = null,
                            tint = if (selectedRole == "PARENT") Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Parent / Guardian",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = if (selectedRole == "PARENT") Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Server Error Banner if any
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

            // Registration Form Card
            AppCard(internalPadding = 20.dp) {
                // Full Name
                AppTextField(
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        if (nameError != null) nameError = null
                    },
                    label = "Full Name",
                    leadingIcon = Icons.Default.Person,
                    errorMessage = nameError,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Email Address
                AppTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        if (emailError != null) emailError = null
                    },
                    label = "Email Address",
                    leadingIcon = Icons.Default.Email,
                    errorMessage = emailError,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Mobile Number
                AppTextField(
                    value = phone,
                    onValueChange = {
                        phone = it
                        if (phoneError != null) phoneError = null
                    },
                    label = "Mobile Number (10 digits)",
                    leadingIcon = Icons.Default.Phone,
                    errorMessage = phoneError,
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Password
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
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Confirm Password
                AppPasswordField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        if (confirmPasswordError != null) confirmPasswordError = null
                    },
                    label = "Confirm Password",
                    leadingIcon = Icons.Default.Lock,
                    errorMessage = confirmPasswordError,
                    passwordVisible = confirmPasswordVisible,
                    onTogglePasswordVisibility = { confirmPasswordVisible = !confirmPasswordVisible },
                    focusedBorderColor = accentColor,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { validateAndSubmit() })
                )

                Spacer(modifier = Modifier.height(20.dp))

                PrimaryButton(
                    text = if (uiState.isLoading) "Creating Account..." else "Create ${if (selectedRole == "PARENT") "Guardian" else "User"} Account",
                    containerColor = accentColor,
                    isLoading = uiState.isLoading,
                    enabled = !uiState.isLoading,
                    onClick = { validateAndSubmit() }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Return to Login
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Already have an account?",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.defaultMinSize(minHeight = AppDimens.MinTouchTarget)
                ) {
                    Text(
                        text = "Sign In",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
