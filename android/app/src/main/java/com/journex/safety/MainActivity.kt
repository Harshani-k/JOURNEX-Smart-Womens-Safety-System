package com.journex.safety

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.journex.safety.data.security.PrivacyPreferences
import com.journex.safety.navigation.NavRoutes
import com.journex.safety.service.JourneyTrackingService
import com.journex.safety.utils.PermissionUtils
import com.journex.safety.utils.ShakeDetector
import com.journex.safety.utils.SmsAndCallHelper
import kotlinx.coroutines.launch
import com.journex.safety.ui.screens.auth.AuthViewModel
import com.journex.safety.ui.screens.auth.ForgotPasswordScreen
import com.journex.safety.ui.screens.auth.LoginSelectionScreen
import com.journex.safety.ui.screens.auth.UserLoginScreen
import com.journex.safety.ui.screens.auth.ParentLoginScreen
import com.journex.safety.ui.screens.auth.RegisterScreen
import com.journex.safety.ui.screens.auth.ResetPasswordScreen
import com.journex.safety.ui.screens.auth.VerifyOtpScreen
import com.journex.safety.ui.screens.parent.ParentDashboardViewModel
import com.journex.safety.ui.screens.parent.ParentDashboardScreen
import com.journex.safety.ui.screens.contacts.ContactsScreen
import com.journex.safety.ui.screens.contacts.ContactsViewModel
import com.journex.safety.ui.screens.dashboard.DashboardScreen
import com.journex.safety.ui.screens.dashboard.DashboardViewModel
import com.journex.safety.ui.screens.history.HistoryScreen
import com.journex.safety.ui.screens.history.HistoryViewModel
import com.journex.safety.ui.screens.journal.IncidentJournalScreen
import com.journex.safety.ui.screens.journal.JournalViewModel
import com.journex.safety.ui.screens.journey.ActiveJourneyScreen
import com.journex.safety.ui.screens.journey.JourneySetupScreen
import com.journex.safety.ui.screens.privacy.PrivacyScreen
import com.journex.safety.ui.screens.profile.ProfileScreen
import com.journex.safety.ui.screens.profile.ProfileViewModel
import com.journex.safety.ui.screens.safeplaces.SafePlacesScreen
import com.journex.safety.ui.screens.safecall.FakeCallScreen
import com.journex.safety.ui.screens.welcome.WelcomeScreen
import com.journex.safety.ui.theme.JournexTheme

class MainActivity : ComponentActivity() {

    private val app by lazy { application as JournexApp }

    private val dashboardViewModel: DashboardViewModel by viewModels {
        DashboardViewModel.provideFactory(
            repository = app.repository,
            emergencyRepository = app.emergencyRepository,
            sessionManager = app.sessionManager,
            journeyRepository = app.journeyRepository,
            checkInRepository = app.checkInRepository,
            safetyEventRepository = app.safetyEventRepository
        )
    }

    private val contactsViewModel: ContactsViewModel by viewModels {
        ContactsViewModel.provideFactory(app.repository)
    }

    private val profileViewModel: ProfileViewModel by viewModels {
        ProfileViewModel.provideFactory(app.repository)
    }

    private val journalViewModel: JournalViewModel by viewModels {
        JournalViewModel.provideFactory(app.repository)
    }

    private val historyViewModel: HistoryViewModel by viewModels {
        HistoryViewModel.provideFactory(app.repository, app.journeyRepository)
    }

    private val authViewModel: AuthViewModel by viewModels {
        AuthViewModel.provideFactory(app.authRepository)
    }

    private val parentDashboardViewModel: ParentDashboardViewModel by viewModels {
        ParentDashboardViewModel.provideFactory(app.parentRepository, app.authRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            JournexTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    val navController = rememberNavController()
                    val dashboardState by dashboardViewModel.uiState.collectAsState()
                    val sessionState by app.sessionManager.sessionState.collectAsState()
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    val showMissingGuardianDialog = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

                    androidx.compose.runtime.DisposableEffect(sessionState.isLoggedIn, sessionState.role) {
                        val privacyPrefs = PrivacyPreferences(this@MainActivity)
                        val detector = if (sessionState.isLoggedIn && sessionState.role == "USER") {
                            ShakeDetector(this@MainActivity) {
                                if (privacyPrefs.isShakeToSosEnabled() && !JourneyTrackingService.isServiceRunning.value) {
                                    scope.launch {
                                        val contacts = app.database.contactDao().getAllContacts()
                                        if (contacts.isEmpty()) {
                                            showMissingGuardianDialog.value = true
                                            return@launch
                                        }
                                        app.emergencyRepository.triggerEmergencySos(
                                            journeyId = dashboardState.activeJourneyId,
                                            triggerType = "SILENT_ALERT"
                                        )
                                        if (privacyPrefs.isOfflineSmsFallbackEnabled()) {
                                            val smsBody = SmsAndCallHelper.buildEmergencySmsBody(
                                                userName = app.sessionManager.getFullName() ?: "Traveler",
                                                triggerType = "SHAKE_SOS",
                                                latitude = null,
                                                longitude = null,
                                                trackingUrl = app.emergencyRepository.lastLiveTrackingUrl
                                            )
                                            SmsAndCallHelper.sendOfflineEmergencySms(
                                                this@MainActivity,
                                                contacts.map { it.phone },
                                                smsBody
                                            )
                                        }
                                        val primary = contacts.firstOrNull { it.isPrimary } ?: contacts.firstOrNull()
                                        if (primary != null) {
                                            SmsAndCallHelper.placeEmergencyCall(this@MainActivity, primary.phone)
                                        }
                                    }
                                }
                            }.also { it.start() }
                        } else null
                        onDispose {
                            detector?.stop()
                        }
                    }

                    if (showMissingGuardianDialog.value) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showMissingGuardianDialog.value = false },
                            title = { androidx.compose.material3.Text("No Guardian Contact Added") },
                            text = {
                                androidx.compose.material3.Text(
                                    "Shake SOS detected, but no trusted guardian number is saved. Add a guardian contact now or place an SOS call to 112?"
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        showMissingGuardianDialog.value = false
                                        navController.navigate(NavRoutes.Contacts.route)
                                    }
                                ) {
                                    androidx.compose.material3.Text("Add Guardian")
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        showMissingGuardianDialog.value = false
                                        SmsAndCallHelper.placeEmergencyCall(this@MainActivity, "112")
                                    }
                                ) {
                                    androidx.compose.material3.Text("Call 112 (SOS)")
                                }
                            }
                        )
                    }

                    val startDestination = remember(sessionState.isLoggedIn, sessionState.role) {
                        when {
                            sessionState.isLoggedIn && sessionState.role == "PARENT" -> NavRoutes.ParentDashboard.route
                            sessionState.isLoggedIn -> NavRoutes.Dashboard.route
                            else -> NavRoutes.Welcome.route
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = startDestination
                    ) {
                        // 1. Welcome Screen
                        composable(NavRoutes.Welcome.route) {
                            WelcomeScreen(
                                onGetStartedClick = {
                                    navController.navigate(NavRoutes.LoginSelection.route)
                                }
                            )
                        }

                        // 1a. Login Role Selection Screen
                        composable(NavRoutes.LoginSelection.route) {
                            LoginSelectionScreen(
                                onNavigateToUserLogin = {
                                    navController.navigate(NavRoutes.UserLogin.route)
                                },
                                onNavigateToParentLogin = {
                                    navController.navigate(NavRoutes.ParentLogin.route)
                                },
                                onNavigateToRegister = {
                                    navController.navigate(NavRoutes.UserRegister.route)
                                }
                            )
                        }

                        // 1b. User Login Screen
                        composable(NavRoutes.UserLogin.route) {
                            UserLoginScreen(
                                viewModel = authViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onLoginSuccess = {
                                    navController.navigate(NavRoutes.Dashboard.route) {
                                        popUpTo(NavRoutes.LoginSelection.route) { inclusive = true }
                                    }
                                },
                                onNavigateToRegister = {
                                    navController.navigate(NavRoutes.UserRegister.route)
                                },
                                onNavigateToForgotPassword = {
                                    authViewModel.startPasswordResetFlow("USER")
                                    navController.navigate(NavRoutes.ForgotPassword.route)
                                }
                            )
                        }

                        // 1c. Parent Login Screen
                        composable(NavRoutes.ParentLogin.route) {
                            ParentLoginScreen(
                                viewModel = authViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onLoginSuccess = {
                                    navController.navigate(NavRoutes.ParentDashboard.route) {
                                        popUpTo(NavRoutes.LoginSelection.route) { inclusive = true }
                                    }
                                },
                                onNavigateToRegister = {
                                    navController.navigate(NavRoutes.ParentRegister.route)
                                },
                                onNavigateToInvitationActivation = {
                                    navController.navigate(NavRoutes.ParentRegister.route)
                                },
                                onNavigateToForgotPassword = {
                                    authViewModel.startPasswordResetFlow("PARENT")
                                    navController.navigate(NavRoutes.ForgotPassword.route)
                                }
                            )
                        }

                        // 1c-bis. Forgot Password -> OTP Verification -> Reset Password Flow
                        composable(NavRoutes.ForgotPassword.route) {
                            ForgotPasswordScreen(
                                viewModel = authViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onOtpSent = {
                                    navController.navigate(NavRoutes.VerifyOtp.route)
                                },
                                onSimVerifiedDirectReset = {
                                    navController.navigate(NavRoutes.ResetPassword.route)
                                }
                            )
                        }

                        composable(NavRoutes.VerifyOtp.route) {
                            VerifyOtpScreen(
                                viewModel = authViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onOtpVerified = {
                                    navController.navigate(NavRoutes.ResetPassword.route)
                                }
                            )
                        }

                        composable(NavRoutes.ResetPassword.route) {
                            ResetPasswordScreen(
                                viewModel = authViewModel,
                                onNavigateBackToForgotPassword = {
                                    navController.popBackStack(NavRoutes.ForgotPassword.route, inclusive = false)
                                },
                                onPasswordResetSuccess = { role ->
                                    val destination = if (role == "PARENT") NavRoutes.ParentLogin.route else NavRoutes.UserLogin.route
                                    navController.navigate(destination) {
                                        popUpTo(NavRoutes.LoginSelection.route) { inclusive = false }
                                    }
                                }
                            )
                        }

                        // 1d. User Register Screen
                        composable(NavRoutes.UserRegister.route) {
                            RegisterScreen(
                                viewModel = authViewModel,
                                initialRole = "USER",
                                onNavigateBack = { navController.popBackStack() },
                                onRegisterSuccess = { role ->
                                    val destination = if (role == "PARENT") NavRoutes.ParentLogin.route else NavRoutes.UserLogin.route
                                    navController.navigate(destination) {
                                        popUpTo(NavRoutes.LoginSelection.route)
                                    }
                                }
                            )
                        }

                        // 1e. Parent Register Screen
                        composable(NavRoutes.ParentRegister.route) {
                            RegisterScreen(
                                viewModel = authViewModel,
                                initialRole = "PARENT",
                                onNavigateBack = { navController.popBackStack() },
                                onRegisterSuccess = { role ->
                                    val destination = if (role == "PARENT") NavRoutes.ParentLogin.route else NavRoutes.UserLogin.route
                                    navController.navigate(destination) {
                                        popUpTo(NavRoutes.LoginSelection.route)
                                    }
                                }
                            )
                        }

                        // 1f. Parent Dashboard Screen
                        composable(NavRoutes.ParentDashboard.route) {
                            ParentDashboardScreen(
                                viewModel = parentDashboardViewModel,
                                onLogout = {
                                    authViewModel.logout {
                                        navController.navigate(NavRoutes.LoginSelection.route) {
                                            popUpTo(0) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 2. User Dashboard
                        composable(NavRoutes.Dashboard.route) {
                            DashboardScreen(
                                viewModel = dashboardViewModel,
                                onNavigateToJourneySetup = {
                                    navController.navigate(NavRoutes.JourneySetup.route)
                                },
                                onNavigateToActiveJourney = {
                                    navController.navigate(NavRoutes.ActiveJourney.route)
                                },
                                onNavigateToContacts = {
                                    navController.navigate(NavRoutes.Contacts.route)
                                },
                                onNavigateToSafePlaces = {
                                    navController.navigate(NavRoutes.SafePlaces.route)
                                },
                                onNavigateToFakeCall = {
                                    navController.navigate(NavRoutes.FakeCall.route)
                                },
                                onNavigateToJournal = {
                                    navController.navigate(NavRoutes.IncidentJournal.route)
                                },
                                onNavigateToHistory = {
                                    navController.navigate(NavRoutes.History.route)
                                },
                                onNavigateToProfile = {
                                    navController.navigate(NavRoutes.Profile.route)
                                },
                                onNavigateToPrivacy = {
                                    navController.navigate(NavRoutes.Privacy.route)
                                },
                                onLogout = {
                                    JourneyTrackingService.stopService(this@MainActivity)
                                    authViewModel.logout {
                                        navController.navigate(NavRoutes.LoginSelection.route) {
                                            popUpTo(0) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 3. Journey Setup Screen
                        composable(NavRoutes.JourneySetup.route) {
                            JourneySetupScreen(
                                onNavigateBack = { navController.popBackStack() },
                                onCreateAndStartJourney = { title, startName, startAddr, sLat, sLng, destName, destAddr, dLat, dLng, etaMins ->
                                    dashboardViewModel.createAndStartRealJourney(
                                        journeyTitle = title,
                                        startName = startName,
                                        startAddress = startAddr,
                                        startLatitude = sLat,
                                        startLongitude = sLng,
                                        destinationName = destName,
                                        destinationAddress = destAddr,
                                        destinationLatitude = dLat,
                                        destinationLongitude = dLng,
                                        etaMinutes = etaMins
                                    )
                                },
                                onJourneyStarted = { journeyId, destination ->
                                    if (PermissionUtils.hasLocationPermission(this@MainActivity)) {
                                        JourneyTrackingService.startService(
                                            context = this@MainActivity,
                                            journeyId = journeyId,
                                            destination = destination,
                                            token = app.sessionManager.getAccessToken()
                                        )
                                    }
                                    navController.navigate(NavRoutes.ActiveJourney.route) {
                                        popUpTo(NavRoutes.Dashboard.route)
                                    }
                                }
                            )
                        }

                        // 4. Active Journey Live Monitoring & Check-In Screen
                        composable(NavRoutes.ActiveJourney.route) {
                            val activeId = dashboardState.activeJourneyId
                            if (activeId == null || activeId <= 0L) {
                                navController.navigate(NavRoutes.Dashboard.route) {
                                    popUpTo(NavRoutes.Dashboard.route) { inclusive = true }
                                }
                            } else {
                                ActiveJourneyScreen(
                                    destination = dashboardState.activeDestination,
                                    etaText = dashboardState.estimatedArrivalText,
                                    journeyId = activeId,
                                    onNavigateBackToDashboard = {
                                        navController.navigate(NavRoutes.Dashboard.route) {
                                            popUpTo(NavRoutes.Dashboard.route) { inclusive = true }
                                        }
                                    },
                                    onCompleteJourney = { id, incognito ->
                                        dashboardViewModel.completeBackendJourney(id, incognito)
                                    },
                                    onCancelJourney = { id, reason ->
                                        dashboardViewModel.cancelBackendJourney(id, reason)
                                    },
                                    onJourneyFinished = {
                                        navController.navigate(NavRoutes.Dashboard.route) {
                                            popUpTo(NavRoutes.Dashboard.route) { inclusive = true }
                                        }
                                    },
                                    onNavigateToFakeCall = {
                                        navController.navigate(NavRoutes.FakeCall.route)
                                    }
                                )
                            }
                        }

                        // 5. Trusted Contacts Screen (Room backed)
                        composable(NavRoutes.Contacts.route) {
                            ContactsScreen(
                                viewModel = contactsViewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 6. Safe Places Directory Screen
                        composable(NavRoutes.SafePlaces.route) {
                            SafePlacesScreen(
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 7. Safety Incident Journal Screen (KeyStore Encrypted Room backed)
                        composable(NavRoutes.IncidentJournal.route) {
                            IncidentJournalScreen(
                                viewModel = journalViewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 8. Personal Safety Profile Screen (Room backed)
                        composable(NavRoutes.Profile.route) {
                            ProfileScreen(
                                viewModel = profileViewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 9. Privacy Controls Screen
                        composable(NavRoutes.Privacy.route) {
                            PrivacyScreen(
                                repository = app.repository,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 10. Journey History & Records Screen (Room backed)
                        composable(NavRoutes.History.route) {
                            HistoryScreen(
                                viewModel = historyViewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        // 11. Safe Exit / Fake Call Screen
                        composable(NavRoutes.FakeCall.route) {
                            FakeCallScreen(
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}
