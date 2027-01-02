package com.journex.safety.ui.screens.journey

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journex.safety.JournexApp
import com.journex.safety.data.remote.UiMessageMapper
import com.journex.safety.data.remote.model.DelayStatusDto
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.data.security.PrivacyPreferences
import com.journex.safety.domain.EtaCalculationResult
import com.journex.safety.domain.EtaCalculator
import com.journex.safety.location.DemoScenario
import com.journex.safety.location.GpsLocationFix
import com.journex.safety.location.RealLocationManager
import com.journex.safety.location.SimulationManager
import com.journex.safety.notification.CheckInNotificationManager
import com.journex.safety.service.JourneyTrackingService
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.components.SosEmergencyButton
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.EmergencyRed
import com.journex.safety.ui.theme.EmergencyRedContainer
import com.journex.safety.ui.theme.EmergencyRedDark
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.GuardianTealContainer
import com.journex.safety.ui.theme.LavenderBorder
import com.journex.safety.ui.theme.LavenderPrimary
import com.journex.safety.ui.theme.LavenderSurface
import com.journex.safety.ui.theme.PurpleDark
import com.journex.safety.ui.theme.PurplePrimary
import com.journex.safety.ui.theme.WarningAmber
import com.journex.safety.ui.theme.WarningAmberContainer
import com.journex.safety.utils.DeviceCompatibilityHelper
import com.journex.safety.utils.PermissionUtils
import com.journex.safety.utils.SmsAndCallHelper
import android.Manifest
import android.os.Build
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TrackingState {
    TRACKING_ACTIVE,
    GPS_PERMISSION_REQUIRED,
    GPS_DISABLED,
    WAITING_FOR_LOCATION,
    SYNC_PENDING,
    TRACKING_STOPPED
}

@Composable
fun ActiveJourneyScreen(
    destination: String?,
    etaText: String?,
    journeyId: Long,
    onNavigateBackToDashboard: () -> Unit,
    onCompleteJourney: suspend (journeyId: Long, incognito: Boolean) -> Result<Unit>,
    onCancelJourney: suspend (journeyId: Long, reason: String) -> Result<Unit>,
    onJourneyFinished: () -> Unit,
    onNavigateToFakeCall: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as JournexApp
    val privacyPrefs = remember { PrivacyPreferences(context) }

    var hasLocationPerm by remember { mutableStateOf(PermissionUtils.hasLocationPermission(context)) }
    var hasNotificationPerm by remember { mutableStateOf(PermissionUtils.hasNotificationPermission(context)) }
    var isOnline by remember { mutableStateOf(PermissionUtils.isNetworkConnected(context)) }
    var isBatteryUnrestricted by remember { mutableStateOf(DeviceCompatibilityHelper.isIgnoringBatteryOptimizations(context)) }
    var batteryGuideDismissed by remember { mutableStateOf(false) }
    val oemGuidance = remember { DeviceCompatibilityHelper.oemBackgroundGuidance() }
    val isGpsHardwareEnabled = RealLocationManager.isLocationEnabled(context)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasLocationPerm = perms.values.any { it }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPerm = granted
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    // Request POST_NOTIFICATIONS & SEND_SMS once so safety alerts & automatic SIM SMS work immediately
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPerm) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (privacyPrefs.isOfflineSmsFallbackEnabled() && !SmsAndCallHelper.hasSmsPermission(context)) {
            smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
        }
    }

    val isServiceRunning by JourneyTrackingService.isServiceRunning.collectAsState()
    val unsyncedCount by app.database.journeyLocationDao()
        .getUnsyncedCountFlow(journeyId)
        .collectAsState(initial = 0)

    val locationManager = remember { RealLocationManager(context) }
    var currentLiveFix by remember { mutableStateOf<GpsLocationFix?>(null) }

    DisposableEffect(hasLocationPerm, isServiceRunning) {
        if (hasLocationPerm && isServiceRunning) {
            locationManager.startUpdates { fix ->
                currentLiveFix = fix
            }
        }
        onDispose {
            locationManager.stopUpdates()
        }
    }

    val trackingState = when {
        !hasLocationPerm -> TrackingState.GPS_PERMISSION_REQUIRED
        !isGpsHardwareEnabled -> TrackingState.GPS_DISABLED
        !isServiceRunning -> TrackingState.TRACKING_STOPPED
        currentLiveFix == null -> TrackingState.WAITING_FOR_LOCATION
        unsyncedCount > 0 -> TrackingState.SYNC_PENDING
        else -> TrackingState.TRACKING_ACTIVE
    }

    val latestCheckIn by app.database.checkInRecordDao().getLatestCheckInFlow(journeyId).collectAsState(initial = null)
    val activeEmergency by app.emergencyRepository.getActiveEmergencyFlow().collectAsState(initial = null)
    val dispatches by (activeEmergency?.let { app.emergencyRepository.getDispatchesForEventFlow(it.id) }
        ?: kotlinx.coroutines.flow.flowOf(emptyList())).collectAsState(initial = emptyList())
    val activeSafetyEvents by app.safetyEventRepository.getActiveEventsFlow(journeyId).collectAsState(initial = emptyList())
    val latestRiskAnalysis by app.riskAnalysisRepository.getLatestRiskFlow(journeyId).collectAsState(initial = null)
    val activeJourneyEntity by app.database.activeJourneyDao().getActiveJourneyFlow().collectAsState(initial = null)

    var countdownSeconds by remember { mutableStateOf(0L) }
    var liveEtaResult by remember { mutableStateOf<EtaCalculationResult?>(null) }
    var liveEtaError by remember { mutableStateOf<String?>(null) }
    var isRefreshingLiveEta by remember { mutableStateOf(false) }
    var liveEtaClockMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var lastEtaRefreshAtMs by remember { mutableStateOf(0L) }
    var lastEtaRefreshLat by remember { mutableStateOf<Double?>(null) }
    var lastEtaRefreshLng by remember { mutableStateOf<Double?>(null) }
    var etaRefreshTrigger by remember { mutableStateOf(0) }
    var showCancelEmergencyDialog by remember { mutableStateOf(false) }
    var showCancelJourneyDialog by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var delayStatus by remember { mutableStateOf<DelayStatusDto?>(null) }
    var isEvaluatingRisk by remember { mutableStateOf(false) }
    var isEndingJourney by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Ensure foreground tracking is active when entering screen for an active journey
    LaunchedEffect(journeyId, hasLocationPerm) {
        if (journeyId > 0 && hasLocationPerm && !isServiceRunning) {
            JourneyTrackingService.startService(
                context = context,
                journeyId = journeyId,
                destination = destination ?: "Destination"
            )
        }
    }

    // Periodic synchronization loop: delay status, active safety events, offline check-ins, and risk
    LaunchedEffect(journeyId) {
        if (journeyId <= 0) return@LaunchedEffect
        app.checkInRepository.ensureActiveCheckIn(
            context = context,
            journeyId = journeyId,
            intervalMinutes = 10,
            gracePeriodMinutes = 6
        )
        while (true) {
            isOnline = PermissionUtils.isNetworkConnected(context)
            isBatteryUnrestricted = DeviceCompatibilityHelper.isIgnoringBatteryOptimizations(context)
            hasNotificationPerm = PermissionUtils.hasNotificationPermission(context)
            app.checkInRepository.syncPendingCheckIns()
            app.checkInRepository.detectMissedCheckIns()
            app.safetyEventRepository.syncPendingEvents()
            app.emergencyRepository.syncPendingEmergencies()
            delayStatus = app.checkInRepository.fetchJourneyDelayStatus(journeyId)
            app.safetyEventRepository.fetchRemoteActiveEvents(journeyId)
            app.riskAnalysisRepository.requestRiskAnalysis(journeyId, forceRecompute = false)
            delay(15_000L)
        }
    }

    // Keep live ETA countdown synchronized with device clock
    LaunchedEffect(journeyId) {
        while (true) {
            delay(15_000L)
            liveEtaClockMs = System.currentTimeMillis()
        }
    }

    // Periodically refresh dynamic ETA from live GPS fix + destination coordinates (every 60s or >=100m move)
    LaunchedEffect(
        journeyId,
        currentLiveFix?.latitude,
        currentLiveFix?.longitude,
        activeJourneyEntity?.destinationLatitude,
        activeJourneyEntity?.destinationLongitude,
        etaRefreshTrigger
    ) {
        val fix = currentLiveFix ?: return@LaunchedEffect
        val dLat = activeJourneyEntity?.destinationLatitude ?: return@LaunchedEffect
        val dLng = activeJourneyEntity?.destinationLongitude ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        val movedKm = if (lastEtaRefreshLat != null && lastEtaRefreshLng != null) {
            OsmGeocodingRepository.computeCorridorDistanceKm(
                lastEtaRefreshLat!!, lastEtaRefreshLng!!, fix.latitude, fix.longitude
            )
        } else {
            Double.MAX_VALUE
        }
        val elapsedMs = now - lastEtaRefreshAtMs
        val shouldRefresh = lastEtaRefreshAtMs == 0L || elapsedMs >= 60_000L || movedKm >= 0.1
        if (!shouldRefresh) return@LaunchedEffect

        isRefreshingLiveEta = true
        lastEtaRefreshAtMs = now
        lastEtaRefreshLat = fix.latitude
        lastEtaRefreshLng = fix.longitude

        val res = app.osmGeocodingRepository.fetchRoutePreview(
            originLat = fix.latitude,
            originLng = fix.longitude,
            destLat = dLat,
            destLng = dLng,
            transitMode = "Auto / Cab"
        )
        isRefreshingLiveEta = false
        res.onSuccess { route ->
            val updatedNow = System.currentTimeMillis()
            liveEtaClockMs = updatedNow
            liveEtaResult = EtaCalculator.calculate(route, "Auto / Cab", updatedNow)
            liveEtaError = null
        }.onFailure { err ->
            liveEtaError = err.localizedMessage ?: "Live ETA refresh unavailable."
        }
    }

    // Sync delivery status while emergency is ACTIVE or ESCALATED
    LaunchedEffect(activeEmergency?.id, activeEmergency?.status, activeEmergency?.serverEventId) {
        val em = activeEmergency
        if (em != null && (em.status == "ACTIVE" || em.status == "ESCALATED")) {
            while (true) {
                if (em.serverEventId != null) {
                    app.emergencyRepository.fetchDeliveryStatus(em.id, em.serverEventId)
                }
                delay(10_000L)
            }
        }
    }

    // Live check-in countdown & missed detection
    LaunchedEffect(latestCheckIn) {
        val checkIn = latestCheckIn
        if (checkIn != null && (checkIn.status == "SCHEDULED" || checkIn.status == "REMINDED")) {
            while (true) {
                val now = System.currentTimeMillis()
                val rem = Math.max(0L, (checkIn.deadlineAt - now) / 1000L)
                countdownSeconds = rem
                if (rem == 0L) {
                    app.checkInRepository.markCheckInMissed(checkIn.id)
                    app.riskAnalysisRepository.requestRiskAnalysis(journeyId, forceRecompute = true)
                    break
                }
                delay(1000L)
            }
        } else {
            countdownSeconds = 0L
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(
                title = "Live Journey Tracking",
                subtitle = destination ?: "Active Journey",
                canNavigateBack = true,
                onNavigateBack = { showExitDialog = true }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            // Offline Connectivity Indicator (accurate local queue visibility)
            if (!isOnline) {
                AppCard(
                    containerColor = WarningAmberContainer,
                    borderColor = WarningAmber,
                    internalPadding = 12.dp
                ) {
                    Text(
                        text = "Offline Mode — GPS tracking & local records active",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = WarningAmber
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (unsyncedCount > 0) {
                            "$unsyncedCount location fix(es) queued locally. Alerts cannot reach guardians over the internet until connectivity returns."
                        } else {
                            "Data will sync automatically when connected. Alerts cannot reach guardians over the internet until connectivity returns."
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Dismissible OEM-specific Battery Optimization Guidance (shown only when restricted)
            if (!isBatteryUnrestricted && !batteryGuideDismissed) {
                AppCard(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    borderColor = LavenderBorder,
                    internalPadding = 12.dp
                ) {
                    Text(
                        text = "Battery Optimization Active (${oemGuidance.manufacturerLabel})",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${oemGuidance.explanation}\nPath: ${oemGuidance.settingsPathHint}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { batteryGuideDismissed = true }) {
                            Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = {
                            DeviceCompatibilityHelper.openBatteryOptimizationSettings(context)
                        }) {
                            Text(
                                "Battery Settings",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PurplePrimary
                            )
                        }
                    }
                }
            }

            // 1. GPS Status Banner
            AppCard(internalPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when (trackingState) {
                                        TrackingState.TRACKING_ACTIVE, TrackingState.SYNC_PENDING -> GuardianTeal
                                        TrackingState.WAITING_FOR_LOCATION -> PurplePrimary
                                        TrackingState.GPS_PERMISSION_REQUIRED, TrackingState.GPS_DISABLED -> WarningAmber
                                        TrackingState.TRACKING_STOPPED -> Color.Gray
                                    }
                                )
                        )
                        Text(
                            text = "REAL GPS MONITORING",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = GuardianTeal,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    StatusBadge(
                        text = when (trackingState) {
                            TrackingState.TRACKING_ACTIVE -> "TRACKING ACTIVE"
                            TrackingState.WAITING_FOR_LOCATION -> "ACQUIRING FIX"
                            TrackingState.SYNC_PENDING -> "SYNC PENDING"
                            TrackingState.GPS_PERMISSION_REQUIRED -> "PERMISSION REQ"
                            TrackingState.GPS_DISABLED -> "GPS DISABLED"
                            TrackingState.TRACKING_STOPPED -> "STOPPED"
                        },
                        containerColor = when (trackingState) {
                            TrackingState.TRACKING_ACTIVE, TrackingState.SYNC_PENDING -> GuardianTealContainer
                            TrackingState.WAITING_FOR_LOCATION -> LavenderPrimary
                            TrackingState.GPS_PERMISSION_REQUIRED, TrackingState.GPS_DISABLED -> WarningAmberContainer
                            TrackingState.TRACKING_STOPPED -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = when (trackingState) {
                            TrackingState.TRACKING_ACTIVE, TrackingState.SYNC_PENDING -> GuardianTeal
                            TrackingState.WAITING_FOR_LOCATION -> PurpleDark
                            TrackingState.GPS_PERMISSION_REQUIRED, TrackingState.GPS_DISABLED -> WarningAmber
                            TrackingState.TRACKING_STOPPED -> Color.Gray
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = destination ?: "Active Destination",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                val activeLiveEta = liveEtaResult
                if (activeLiveEta != null) {
                    val remMins = EtaCalculator.remainingMinutes(activeLiveEta.arrivalTimeMs, liveEtaClockMs)
                    val arrLabel = EtaCalculator.formatArrivalTimestamp(activeLiveEta.arrivalTimeMs, liveEtaClockMs)
                    Text(
                        text = "Live ETA: $arrLabel • ${EtaCalculator.formatDurationMinutes(remMins.coerceAtLeast(1))} left • ${activeLiveEta.formattedDistance}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = GuardianTeal,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Updated ${activeLiveEta.formattedCalculatedAt} • No live traffic • Planned: ${etaText ?: "—"} • Journey #$journeyId",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Expected Arrival: ${etaText ?: "Calculating..."} • Journey #$journeyId",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (liveEtaError != null && !isRefreshingLiveEta) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = liveEtaError!!,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = WarningAmber,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            lastEtaRefreshAtMs = 0L
                            etaRefreshTrigger++
                        }) {
                            Text("Retry ETA", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Live GPS Telemetry Card
            AppCard(
                containerColor = LavenderSurface.copy(alpha = 0.5f),
                borderColor = LavenderBorder,
                internalPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isServiceRunning) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                            contentDescription = "GPS Fix",
                            tint = PurplePrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Live Coordinates & Telemetry",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                            fontWeight = FontWeight.Bold,
                            color = PurpleDark
                        )
                    }

                    if (isServiceRunning) {
                        StatusBadge(
                            text = "Service ON",
                            containerColor = GuardianTealContainer,
                            contentColor = GuardianTeal
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val loc = currentLiveFix
                if (loc != null) {
                    val latStr = String.format(Locale.US, "%.5f° %s", Math.abs(loc.latitude), if (loc.latitude >= 0) "N" else "S")
                    val lngStr = String.format(Locale.US, "%.5f° %s", Math.abs(loc.longitude), if (loc.longitude >= 0) "E" else "W")

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(text = "Coordinates", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text = "$latStr, $lngStr", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(text = "Accuracy", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "± ${loc.accuracy.toInt()} m",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.Bold,
                                color = if (loc.accuracy <= 25f) GuardianTeal else WarningAmber
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(text = "Last GPS Fix", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                            Text(text = timeFormat.format(Date(loc.timestamp)), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), fontWeight = FontWeight.SemiBold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(text = "Speed", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val speedKmH = loc.speed?.let { it * 3.6f } ?: 0f
                            Text(text = "${String.format(Locale.US, "%.1f", speedKmH)} km/h", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Text(
                        text = if (!hasLocationPerm) "Location permission required to stream real GPS coordinates."
                        else if (!isGpsHardwareEnabled) "Device GPS is disabled. Please enable Location Services in Settings."
                        else if (!isServiceRunning) "Foreground tracking service is currently stopped."
                        else "Acquiring satellite GPS fix...",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (unsyncedCount == 0) Icons.Default.CloudDone else Icons.Default.CloudUpload,
                            contentDescription = "Sync",
                            tint = if (unsyncedCount == 0) GuardianTeal else WarningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (unsyncedCount == 0) "Telemetry Synced" else "Sync Pending ($unsyncedCount fixes)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = if (unsyncedCount == 0) GuardianTeal else WarningAmber
                        )
                    }

                    if (!isServiceRunning) {
                        PrimaryButton(
                            text = "Start GPS",
                            icon = Icons.Default.PlayArrow,
                            modifier = Modifier.width(140.dp),
                            onClick = {
                                if (PermissionUtils.hasLocationPermission(context)) {
                                    JourneyTrackingService.startService(
                                        context = context,
                                        journeyId = journeyId,
                                        destination = destination ?: "Destination"
                                    )
                                } else {
                                    permissionLauncher.launch(PermissionUtils.REQUIRED_LOCATION_PERMISSIONS)
                                }
                            }
                        )
                    } else {
                        SecondaryButton(
                            text = "Pause GPS",
                            icon = Icons.Default.Stop,
                            contentColor = EmergencyRed,
                            borderColor = EmergencyRed.copy(alpha = 0.5f),
                            modifier = Modifier.width(130.dp),
                            onClick = {
                                JourneyTrackingService.stopService(context)
                            }
                        )
                    }
                }
            }

            // 2.5 Journey Delay Banner
            val delayInfo = delayStatus
            if (delayInfo != null && delayInfo.isDelayed) {
                AppCard(
                    containerColor = WarningAmberContainer,
                    borderColor = WarningAmber,
                    internalPadding = 12.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Delay Alert",
                            tint = WarningAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "JOURNEY DELAY DETECTED",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF7A4A00)
                            )
                            Text(
                                text = "Trip has exceeded expected arrival by ${delayInfo.minutesDelayed} mins. Adaptive check-in interval shortened.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = Color(0xFF5A3500)
                            )
                        }
                    }
                }
            }

            // 2.7 Route Deviation & Unexpected Stop Safety Events
            activeSafetyEvents.forEach { event ->
                val isDeviation = event.eventType == "ROUTE_DEVIATION"
                AppCard(
                    containerColor = if (isDeviation) WarningAmberContainer else LavenderSurface,
                    borderColor = if (isDeviation) WarningAmber else PurplePrimary,
                    internalPadding = 12.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isDeviation) Icons.Default.Navigation else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (isDeviation) WarningAmber else PurplePrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isDeviation) "ROUTE DEVIATION DETECTED" else "UNEXPECTED STOP DETECTED",
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDeviation) Color(0xFF7A4A00) else PurpleDark
                                )
                                Text(
                                    text = event.triggerReason,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SecondaryButton(
                                text = "Acknowledge",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        app.safetyEventRepository.acknowledgeEvent(journeyId, event.id)
                                    }
                                }
                            )
                            PrimaryButton(
                                text = "Mark Safe",
                                containerColor = GuardianTeal,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        app.safetyEventRepository.resolveEvent(
                                            journeyId = journeyId,
                                            localEventId = event.id,
                                            notes = "Confirmed expected detour/stop by traveler"
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 3. Adaptive Safety Check-In Card
            AppCard(internalPadding = 14.dp) {
                val curCheckIn = latestCheckIn
                val isConfirmed = curCheckIn?.status == "CONFIRMED_SAFE" || curCheckIn?.status == "CONFIRMED"
                val isMissed = curCheckIn?.status == "MISSED"

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Adaptive Safety Check-In",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.Bold
                    )
                    StatusBadge(
                        text = curCheckIn?.status ?: "STANDBY",
                        containerColor = when {
                            isConfirmed -> GuardianTealContainer
                            isMissed -> EmergencyRedContainer
                            else -> LavenderSurface
                        },
                        contentColor = when {
                            isConfirmed -> GuardianTeal
                            isMissed -> EmergencyRed
                            else -> PurpleDark
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (curCheckIn != null) {
                    if (curCheckIn.status == "SCHEDULED" || curCheckIn.status == "REMINDED") {
                        Text(
                            text = "Confirm your safety before the check-in deadline expires.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Time remaining to confirm:",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                            )
                            StatusBadge(
                                text = "${countdownSeconds}s",
                                containerColor = if (countdownSeconds <= 60) EmergencyRedContainer else LavenderPrimary,
                                contentColor = if (countdownSeconds <= 60) EmergencyRed else PurpleDark
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        PrimaryButton(
                            text = "I Am Safe — Confirm Check-In",
                            icon = Icons.Default.CheckCircle,
                            containerColor = GuardianTeal,
                            onClick = {
                                scope.launch {
                                    val result = app.checkInRepository.confirmSafety(
                                        journeyId = journeyId,
                                        checkInId = curCheckIn.id
                                    )
                                    CheckInNotificationManager.cancelNotification(context)
                                    if (result?.status == "CONFIRMED_SAFE") {
                                        val isHighRisk = latestRiskAnalysis?.riskCategory in listOf("HIGH", "CRITICAL")
                                        val nextInterval = if (delayStatus?.isDelayed == true || isHighRisk) 5 else 10
                                        app.checkInRepository.scheduleNextCheckIn(
                                            context = context,
                                            journeyId = journeyId,
                                            intervalMinutes = nextInterval,
                                            gracePeriodMinutes = 6
                                        )
                                        snackbarHostState.showSnackbar("Check-in confirmed. Next check-in scheduled in $nextInterval mins.")
                                    }
                                }
                            }
                        )
                    } else if (isMissed) {
                        Text(
                            text = "A safety check-in deadline passed without confirmation. Please schedule a new check-in or trigger SOS if you need help.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = EmergencyRed
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        PrimaryButton(
                            text = "Schedule Immediate Safety Check-In",
                            icon = Icons.Default.CheckCircle,
                            containerColor = PurplePrimary,
                            onClick = {
                                scope.launch {
                                    app.checkInRepository.scheduleNextCheckIn(
                                        context = context,
                                        journeyId = journeyId,
                                        intervalMinutes = 5,
                                        gracePeriodMinutes = 6
                                    )
                                    snackbarHostState.showSnackbar("New safety check-in scheduled.")
                                }
                            }
                        )
                    } else if (isConfirmed) {
                        StatusBadge(
                            text = "Check-in verified safely.",
                            containerColor = GuardianTealContainer,
                            contentColor = GuardianTeal
                        )
                    }
                }
            }

            // 4. Explainable ML Risk Analysis Card (Random Forest)
            val currentRisk = latestRiskAnalysis
            val riskCat = currentRisk?.riskCategory ?: "LOW"
            val riskScore = currentRisk?.riskScore ?: 0.05f
            val factors = remember(currentRisk?.contributingFactorsJson) {
                currentRisk?.let { app.riskAnalysisRepository.parseContributingFactors(it.contributingFactorsJson) }
                    ?: emptyList()
            }

            val categoryColor = when (riskCat) {
                "LOW" -> GuardianTeal
                "MODERATE" -> WarningAmber
                "HIGH" -> Color(0xFFE65100)
                "CRITICAL" -> EmergencyRed
                else -> GuardianTeal
            }
            val categoryContainerColor = when (riskCat) {
                "LOW" -> GuardianTealContainer
                "MODERATE" -> WarningAmberContainer
                "HIGH" -> Color(0xFFFFE0B2)
                "CRITICAL" -> Color(0xFFFFCDD2)
                else -> GuardianTealContainer
            }

            AppCard(
                containerColor = LavenderSurface.copy(alpha = 0.5f),
                borderColor = if (riskCat in listOf("HIGH", "CRITICAL")) categoryColor else LavenderBorder,
                internalPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Analytics,
                            contentDescription = "ML Risk",
                            tint = PurplePrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "ML Journey Risk Assessment",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                            fontWeight = FontWeight.Bold,
                            color = PurpleDark
                        )
                    }

                    StatusBadge(
                        text = "$riskCat RISK",
                        containerColor = categoryContainerColor,
                        contentColor = categoryColor
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Telemetry Risk Score (${currentRisk?.modelVersion ?: "1.0.0-rf"})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(riskScore * 100).toInt()}% (${String.format(Locale.US, "%.2f", riskScore)})",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = categoryColor
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                LinearProgressIndicator(
                    progress = { riskScore.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = categoryColor,
                    trackColor = LavenderBorder
                )

                if (factors.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Contributing Factors:",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.Bold,
                        color = PurpleDark
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        factors.forEach { f ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = f.factor,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = f.description,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                StatusBadge(
                                    text = f.impact,
                                    containerColor = when (f.impact) {
                                        "CRITICAL" -> EmergencyRedContainer
                                        "HIGH", "MODERATE" -> WarningAmberContainer
                                        "POSITIVE" -> GuardianTealContainer
                                        else -> LavenderSurface
                                    },
                                    contentColor = when (f.impact) {
                                        "CRITICAL" -> EmergencyRed
                                        "HIGH", "MODERATE" -> WarningAmber
                                        "POSITIVE" -> GuardianTeal
                                        else -> PurpleDark
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Evaluates route deviation, unexpected stops, delays, and check-in telemetry only. Does not predict crimes.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    SecondaryButton(
                        text = if (isEvaluatingRisk) "Evaluating..." else "Re-Evaluate Risk",
                        icon = Icons.Default.Refresh,
                        enabled = !isEvaluatingRisk,
                        modifier = Modifier.width(170.dp),
                        onClick = {
                            scope.launch {
                                isEvaluatingRisk = true
                                val res = app.riskAnalysisRepository.requestRiskAnalysis(journeyId, forceRecompute = true)
                                isEvaluatingRisk = false
                                res.onFailure { err ->
                                    snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to evaluate risk.")
                                }
                            }
                        }
                    )
                }
            }

            // 5. Active Emergency Escalation Monitor
            val emergency = activeEmergency
            if (emergency != null) {
                AppCard(
                    containerColor = EmergencyRedContainer.copy(alpha = 0.5f),
                    borderColor = EmergencyRed,
                    internalPadding = 12.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Active Emergency",
                            tint = EmergencyRed,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "EMERGENCY SOS ${emergency.status}",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                                fontWeight = FontWeight.Bold,
                                color = EmergencyRed
                            )
                            Text(
                                text = "Escalation Level ${emergency.currentEscalationLevel} of ${emergency.maxEscalationLevel} • ${
                                    if (emergency.syncStatus == "SYNCED") "Synced with server" else "Queued offline (${emergency.syncStatus})"
                                }",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        StatusBadge(
                            text = emergency.status,
                            containerColor = EmergencyRed,
                            contentColor = Color.White
                        )
                    }

                    if (dispatches.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            dispatches.forEach { d ->
                                val isMock = d.status == "MOCK_LOGGED" || (d.providerMessageId?.startsWith("mock_sms_") == true)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "L${d.escalationLevel}: ${d.contactName}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = UiMessageMapper.mapEmergencyDispatchStatus(d.status, isMock),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (d.status.contains("FAIL")) EmergencyRed else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PrimaryButton(
                            text = "I Am Safe",
                            containerColor = GuardianTeal,
                            modifier = Modifier.weight(1f),
                            onClick = { showCancelEmergencyDialog = true }
                        )

                        if (emergency.currentEscalationLevel < emergency.maxEscalationLevel) {
                            SecondaryButton(
                                text = "Escalate",
                                contentColor = EmergencyRedDark,
                                borderColor = EmergencyRed.copy(alpha = 0.5f),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        val escRes = app.emergencyRepository.escalateEmergency(emergency.id, emergency.serverEventId)
                                        escRes.onSuccess { newLevel ->
                                            if (newLevel >= emergency.maxEscalationLevel &&
                                                privacyPrefs.isAutoCallTier3Enabled()
                                            ) {
                                                val primaryPhone = dispatches.firstOrNull()?.contactPhone
                                                if (!primaryPhone.isNullOrBlank()) {
                                                    SmsAndCallHelper.placeEmergencyCall(context, primaryPhone)
                                                }
                                            }
                                        }.onFailure { err ->
                                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Escalation failed.")
                                        }
                                    }
                                }
                            )
                        }

                        if (dispatches.isNotEmpty()) {
                            val primaryPhone = dispatches.first().contactPhone
                            SecondaryButton(
                                text = "Dial",
                                icon = Icons.Default.Phone,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$primaryPhone"))
                                    context.startActivity(intent)
                                }
                            )
                        }
                    }
                }
            }

            // 6. SOS Emergency Button
            SosEmergencyButton(
                onEmergencyTriggered = {
                    scope.launch {
                        val res = app.emergencyRepository.triggerEmergencySos(
                            journeyId = journeyId,
                            triggerType = "MANUAL_SOS",
                            latitude = currentLiveFix?.latitude,
                            longitude = currentLiveFix?.longitude,
                            accuracy = currentLiveFix?.accuracy
                        )
                        res.onSuccess { ev ->
                            var simSent = 0
                            if (privacyPrefs.isOfflineSmsFallbackEnabled()) {
                                val contacts = app.database.contactDao().getAllContacts()
                                val smsBody = SmsAndCallHelper.buildEmergencySmsBody(
                                    userName = app.sessionManager.getFullName() ?: "Traveler",
                                    triggerType = "MANUAL_SOS",
                                    latitude = currentLiveFix?.latitude,
                                    longitude = currentLiveFix?.longitude,
                                    trackingUrl = app.emergencyRepository.lastLiveTrackingUrl
                                )
                                simSent = SmsAndCallHelper.sendOfflineEmergencySms(
                                    context = context,
                                    phoneNumbers = contacts.map { it.phone },
                                    message = smsBody
                                )
                            }
                            val msg = when {
                                ev.syncStatus == "SYNCED" && simSent > 0 ->
                                    "SOS recorded on server & sent via SIM SMS to $simSent guardian(s)."
                                ev.syncStatus == "SYNCED" ->
                                    "Emergency event recorded on server. Check delivery status per contact."
                                simSent > 0 ->
                                    "OFFLINE — Sent SIM SMS to $simSent guardian(s) and queued SOS for server sync."
                                else ->
                                    "OFFLINE — SOS NOT YET DELIVERED. Queued locally and will retry when connected."
                            }
                            snackbarHostState.showSnackbar(msg)
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Emergency trigger failed — alert not delivered.")
                        }
                    }
                }
            )

            // 7. Discreet Silent Safety Alert
            SecondaryButton(
                text = "Discreet Silent Alert (No Sirens)",
                icon = Icons.AutoMirrored.Filled.VolumeOff,
                onClick = {
                    scope.launch {
                        val res = app.emergencyRepository.triggerEmergencySos(
                            journeyId = journeyId,
                            triggerType = "SILENT_ALERT",
                            latitude = currentLiveFix?.latitude,
                            longitude = currentLiveFix?.longitude,
                            accuracy = currentLiveFix?.accuracy
                        )
                        res.onSuccess { ev ->
                            var simSent = 0
                            if (privacyPrefs.isOfflineSmsFallbackEnabled()) {
                                val contacts = app.database.contactDao().getAllContacts()
                                val smsBody = SmsAndCallHelper.buildEmergencySmsBody(
                                    userName = app.sessionManager.getFullName() ?: "Traveler",
                                    triggerType = "SILENT_ALERT",
                                    latitude = currentLiveFix?.latitude,
                                    longitude = currentLiveFix?.longitude,
                                    trackingUrl = app.emergencyRepository.lastLiveTrackingUrl
                                )
                                simSent = SmsAndCallHelper.sendOfflineEmergencySms(
                                    context = context,
                                    phoneNumbers = contacts.map { it.phone },
                                    message = smsBody
                                )
                            }
                            val msg = when {
                                ev.syncStatus == "SYNCED" && simSent > 0 ->
                                    "Silent alert recorded & sent via SIM SMS to $simSent guardian(s)."
                                ev.syncStatus == "SYNCED" ->
                                    "Silent safety alert recorded on server."
                                simSent > 0 ->
                                    "OFFLINE — Sent silent SIM SMS to $simSent guardian(s) and queued for sync."
                                else ->
                                    "OFFLINE — Silent alert queued locally (NOT yet delivered). Will sync when connected."
                            }
                            snackbarHostState.showSnackbar(msg)
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Silent alert was not delivered.")
                        }
                    }
                }
            )

            // 7b. Quick Safe Exit / Fake Call
            SecondaryButton(
                text = "Safe Exit / Fake Call",
                icon = Icons.Default.Phone,
                onClick = onNavigateToFakeCall
            )

            // 7b-2. Share 24h Temporary Live Status Link
            SecondaryButton(
                text = "Share 24h Live Status Link",
                icon = Icons.Default.Share,
                onClick = {
                    scope.launch {
                        try {
                            val resp = com.journex.safety.data.remote.RetrofitClient.journeyApi.getShareLink(journeyId)
                            val data = resp.body()?.data
                            if (resp.isSuccessful && data != null) {
                                val baseUrl = com.journex.safety.data.remote.RetrofitClient.BASE_URL.trimEnd('/')
                                val shareUrl = "$baseUrl${data.trackPath}"
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Track my JOURNEX live safety status (valid 24h): $shareUrl"
                                    )
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share 24h Live Status Link"))
                            } else {
                                snackbarHostState.showSnackbar("Unable to generate 24h link (HTTP ${resp.code()}).")
                            }
                        } catch (e: Exception) {
                            snackbarHostState.showSnackbar(e.localizedMessage ?: "Network error generating 24h link.")
                        }
                    }
                }
            )

            // 7c. Demo Simulation Mode (Viva / Evaluator Playback)
            val isDemoEnabled by SimulationManager.isDemoModeEnabled.collectAsState()
            val demoStatus by SimulationManager.statusMessage.collectAsState()
            val activeScenario by SimulationManager.activeScenario.collectAsState()
            AppCard(internalPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Demo Simulation Mode (Viva)",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = demoStatus,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = isDemoEnabled,
                        onCheckedChange = { SimulationManager.setDemoModeEnabled(it) }
                    )
                }

                if (isDemoEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SecondaryButton(
                            text = if (activeScenario == DemoScenario.NORMAL_COMMUTE) "Playing..." else "Normal",
                            modifier = Modifier.weight(1f),
                            onClick = { SimulationManager.startScenario(DemoScenario.NORMAL_COMMUTE) }
                        )
                        SecondaryButton(
                            text = if (activeScenario == DemoScenario.ROUTE_DEVIATION) "Playing..." else "Deviate",
                            modifier = Modifier.weight(1f),
                            contentColor = WarningAmber,
                            onClick = { SimulationManager.startScenario(DemoScenario.ROUTE_DEVIATION) }
                        )
                        SecondaryButton(
                            text = if (activeScenario == DemoScenario.UNEXPECTED_STOP) "Playing..." else "Stop",
                            modifier = Modifier.weight(1f),
                            contentColor = EmergencyRed,
                            onClick = { SimulationManager.startScenario(DemoScenario.UNEXPECTED_STOP) }
                        )
                    }
                }
            }

            // 8. Arrived Safely End Journey Button
            PrimaryButton(
                text = if (isEndingJourney) "Completing Journey..." else "End Journey (Arrived Safely)",
                icon = Icons.Default.CheckCircle,
                containerColor = GuardianTeal,
                isLoading = isEndingJourney,
                enabled = !isEndingJourney,
                onClick = {
                    scope.launch {
                        isEndingJourney = true
                        JourneyTrackingService.stopService(context)
                        CheckInNotificationManager.cancelNotification(context)
                        CheckInNotificationManager.cancelCheckInAlarm(context)
                        val res = onCompleteJourney(journeyId, privacyPrefs.isIncognitoJourneyMode())
                        isEndingJourney = false
                        res.onSuccess {
                            onJourneyFinished()
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Unable to complete journey.")
                        }
                    }
                }
            )

            // 9. Cancel Journey Button
            SecondaryButton(
                text = "Cancel Journey",
                icon = Icons.Default.Cancel,
                contentColor = EmergencyRed,
                borderColor = EmergencyRed.copy(alpha = 0.4f),
                enabled = !isEndingJourney,
                onClick = { showCancelJourneyDialog = true }
            )

            Spacer(modifier = Modifier.height(10.dp))
        }
    }

    if (showCancelEmergencyDialog && activeEmergency != null) {
        val emId = activeEmergency!!.id
        val srvId = activeEmergency!!.serverEventId
        val configuredDuressPin = remember { privacyPrefs.getDuressPin() }
        var enteredPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCancelEmergencyDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Confirm Safe",
                    tint = GuardianTeal,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = { Text("Confirm You Are Safe", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This will cancel the active emergency alert and send safe confirmation notices to contacted guardians.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (configuredDuressPin.isNotBlank()) {
                        androidx.compose.material3.OutlinedTextField(
                            value = enteredPin,
                            onValueChange = { enteredPin = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("Safety PIN (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = "Confirm Safe",
                    containerColor = GuardianTeal,
                    modifier = Modifier.width(130.dp),
                    onClick = {
                        showCancelEmergencyDialog = false
                        scope.launch {
                            if (configuredDuressPin.isNotBlank() && enteredPin == configuredDuressPin) {
                                // Duress PIN decoy: show cancelled message on screen while silently escalating
                                app.emergencyRepository.escalateEmergency(emId, srvId)
                                snackbarHostState.showSnackbar("Emergency alert cancelled.")
                            } else {
                                app.emergencyRepository.cancelEmergency(
                                    eventId = emId,
                                    serverEventId = srvId,
                                    cancellationReason = "Traveler confirmed safe via app"
                                )
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showCancelEmergencyDialog = false }) {
                    Text("Keep Alert Active")
                }
            }
        )
    }

    if (showCancelJourneyDialog) {
        AlertDialog(
            onDismissRequest = { showCancelJourneyDialog = false },
            title = { Text("Cancel Active Journey?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = { Text("This stops GPS tracking and marks the journey as cancelled on the server.", style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                PrimaryButton(
                    text = "Cancel Trip",
                    containerColor = EmergencyRed,
                    modifier = Modifier.width(130.dp),
                    onClick = {
                        showCancelJourneyDialog = false
                        scope.launch {
                            isEndingJourney = true
                            JourneyTrackingService.stopService(context)
                            CheckInNotificationManager.cancelNotification(context)
                            CheckInNotificationManager.cancelCheckInAlarm(context)
                            val res = onCancelJourney(journeyId, "Cancelled by traveler")
                            isEndingJourney = false
                            res.onSuccess { onJourneyFinished() }
                                .onFailure { err ->
                                    snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to cancel journey.")
                                }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showCancelJourneyDialog = false }) {
                    Text("Keep Monitoring")
                }
            }
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Leave Live Monitoring Screen?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = { Text("Your journey monitoring and foreground GPS service will continue running in the background. Return to Dashboard?", style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitDialog = false
                        onNavigateBackToDashboard()
                    }
                ) {
                    Text("Return to Dashboard", fontWeight = FontWeight.Bold, color = PurplePrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("Stay on Tracking")
                }
            }
        )
    }
}
