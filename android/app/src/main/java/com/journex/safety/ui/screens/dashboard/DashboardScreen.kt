package com.journex.safety.ui.screens.dashboard

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.journex.safety.JournexApp
import com.journex.safety.data.security.PrivacyPreferences
import com.journex.safety.utils.SmsAndCallHelper
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.JourneyStatusCard
import com.journex.safety.ui.components.PriorityActionCard
import com.journex.safety.ui.components.SectionHeader
import com.journex.safety.ui.components.SosEmergencyButton
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderPrimary
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurpleDark
import com.journex.safety.ui.theme.PurplePrimary

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToJourneySetup: () -> Unit,
    onNavigateToActiveJourney: () -> Unit,
    onNavigateToContacts: () -> Unit,
    onNavigateToSafePlaces: () -> Unit,
    onNavigateToFakeCall: () -> Unit = {},
    onNavigateToJournal: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToPrivacy: () -> Unit,
    onLogout: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val privacyPrefs = remember { PrivacyPreferences(context) }
    val smsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (privacyPrefs.isOfflineSmsFallbackEnabled() && !SmsAndCallHelper.hasSmsPermission(context)) {
            smsPermLauncher.launch(Manifest.permission.SEND_SMS)
        }
    }

    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbarMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "JOURNEX",
                canNavigateBack = false,
                actions = {
                    IconButton(
                        onClick = onNavigateToPrivacy,
                        modifier = Modifier.size(AppDimens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Privacy Controls",
                            tint = PurplePrimary,
                            modifier = Modifier.size(AppDimens.SecondaryIconSize)
                        )
                    }
                    IconButton(
                        onClick = onNavigateToProfile,
                        modifier = Modifier.size(AppDimens.MinTouchTarget)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(LavenderPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "Profile",
                                tint = PurpleDark,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onLogout,
                        modifier = Modifier.size(AppDimens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign Out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(AppDimens.SecondaryIconSize)
                        )
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Welcome Greeting Header
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Column {
                    Text(
                        text = "Hello, ${uiState.userName}",
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Your journey is protected by autonomous safety check-ins",
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Current Safety Status Overview Card
            item {
                AppCard(
                    internalPadding = 14.dp,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                    elevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = "System Safety Status",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "System Safety Status",
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (uiState.isJourneyActive) "Real-time GPS broadcast active" else "Monitoring triggers on standby",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        StatusBadge(
                            text = if (uiState.isJourneyActive) "Tracking" else "Nominal",
                            containerColor = if (uiState.isJourneyActive) {
                                GuardianTealContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (uiState.isJourneyActive) {
                                GuardianTeal
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                    }
                }
            }

            // Priority 1: Journey Status Hero Card (Prominent Start Action)
            item {
                JourneyStatusCard(
                    isJourneyActive = uiState.isJourneyActive,
                    destinationName = uiState.activeDestination,
                    etaText = uiState.estimatedArrivalText,
                    onStartJourneyClick = onNavigateToJourneySetup,
                    onViewActiveJourneyClick = onNavigateToActiveJourney
                )
            }

            // Priority 2: Accessible SOS Emergency Panic Trigger
            item {
                SosEmergencyButton(
                    onEmergencyTriggered = {
                        viewModel.triggerEmergencySos { trackingUrl ->
                            if (privacyPrefs.isOfflineSmsFallbackEnabled()) {
                                scope.launch {
                                    val app = context.applicationContext as JournexApp
                                    val contacts = app.database.contactDao().getAllContacts()
                                    val smsBody = SmsAndCallHelper.buildEmergencySmsBody(
                                        userName = app.sessionManager.getFullName() ?: "Traveler",
                                        triggerType = "MANUAL_SOS",
                                        latitude = null,
                                        longitude = null,
                                        trackingUrl = trackingUrl ?: app.emergencyRepository.lastLiveTrackingUrl
                                    )
                                    SmsAndCallHelper.sendOfflineEmergencySms(
                                        context = context,
                                        phoneNumbers = contacts.map { it.phone },
                                        message = smsBody
                                    )
                                }
                            }
                        }
                    }
                )
            }

            // Section Header: Core Safety Tools
            item {
                SectionHeader(title = "Core Safety Tools")
            }

            // Priority 3: Trusted Contacts Card (Compact, fixed horizontal badge)
            item {
                PriorityActionCard(
                    title = "Trusted Emergency Contacts",
                    subtitle = "${uiState.trustedContactsCount} guardians verified & connected",
                    icon = Icons.Default.People,
                    iconTint = PurplePrimary,
                    iconContainerColor = LavenderSurface,
                    badgeText = "${uiState.trustedContactsCount} Connected",
                    onClick = onNavigateToContacts
                )
            }

            // Priority 4: Safe Places Directory
            item {
                PriorityActionCard(
                    title = "Safe Places Directory",
                    subtitle = "Nearby 24/7 verified police, hospitals & transit hubs",
                    icon = Icons.Default.LocalHospital,
                    iconTint = GuardianTeal,
                    iconContainerColor = GuardianTealContainer,
                    badgeText = "${uiState.safePlacesNearbyCount} Havens",
                    onClick = onNavigateToSafePlaces
                )
            }

            // Priority 4b: Safe Exit / Fake Call
            item {
                PriorityActionCard(
                    title = "Safe Exit / Fake Call",
                    subtitle = "Trigger a realistic incoming call to exit unsafe situations",
                    icon = Icons.Default.PhoneInTalk,
                    iconTint = PurplePrimary,
                    iconContainerColor = LavenderSurface,
                    badgeText = "Instant",
                    onClick = onNavigateToFakeCall
                )
            }

            // Priority 5: Safety Incident Journal
            item {
                PriorityActionCard(
                    title = "Safety Incident Journal",
                    subtitle = "Privately log incidents, plate numbers & travel notes",
                    icon = Icons.Default.Book,
                    iconTint = Color(0xFF6A1B9A),
                    iconContainerColor = LavenderPrimary.copy(alpha = 0.5f),
                    badgeText = "${uiState.journalEntriesCount} Logs",
                    onClick = onNavigateToJournal
                )
            }

            // Section Header: Journey Records
            item {
                SectionHeader(title = "Journey Records")
            }

            // Feature 6: Journey History & Safety Records
            item {
                PriorityActionCard(
                    title = "Journey History & Records",
                    subtitle = "Review past trips, routes and check-in adherence",
                    icon = Icons.Default.History,
                    iconTint = Color(0xFF455A64),
                    iconContainerColor = Color(0xFFECEFF1),
                    onClick = onNavigateToHistory
                )
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
