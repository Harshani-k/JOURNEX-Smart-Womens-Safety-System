package com.journex.safety.ui.screens.journey

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.location.Geocoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.journex.safety.JournexApp
import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.location.RealLocationManager
import com.journex.safety.ui.components.AppCard
import com.journex.safety.ui.components.AppDimens
import com.journex.safety.ui.components.AppTopBar
import com.journex.safety.ui.components.ErrorState
import com.journex.safety.ui.components.PrimaryButton
import com.journex.safety.ui.components.SecondaryButton
import com.journex.safety.ui.components.StatusBadge
import com.journex.safety.ui.theme.GuardianTeal
import com.journex.safety.ui.theme.PurplePrimary
import com.journex.safety.ui.theme.WarningAmber
import com.journex.safety.utils.BackgroundPermissionStrategy
import com.journex.safety.utils.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

@SuppressLint("MissingPermission")
@Composable
fun JourneySetupScreen(
    onNavigateBack: () -> Unit,
    onCreateAndStartJourney: suspend (
        journeyTitle: String,
        startName: String,
        startAddress: String,
        startLat: Double?,
        startLng: Double?,
        destinationName: String,
        destinationAddress: String,
        destLat: Double?,
        destLng: Double?,
        etaMinutes: Int
    ) -> Result<Long>,
    onJourneyStarted: (journeyId: Long, destination: String) -> Unit,
    locationDataSource: DestinationLocationDataSource? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hostActivity = remember(context) { context.findActivity() }

    val resolvedDataSource = remember(locationDataSource, context) {
        locationDataSource
            ?: (context.applicationContext as? JournexApp)?.osmGeocodingRepository
            ?: OsmGeocodingRepository(isNetworkAvailable = { PermissionUtils.isNetworkConnected(context) })
    }

    val setupViewModel: JourneySetupViewModel = viewModel(
        factory = JourneySetupViewModel.provideFactory(resolvedDataSource)
    )
    val uiState by setupViewModel.uiState.collectAsState()

    suspend fun fetchCurrentOriginGps() {
        val hasFine = PermissionUtils.hasPreciseLocationPermission(context)
        val hasCoarse = PermissionUtils.hasCoarseLocationPermission(context)
        val gpsEnabled = RealLocationManager.isLocationEnabled(context)
        val hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)

        val readyToFetch = setupViewModel.evaluateLocationEnvironment(
            hasFine = hasFine,
            hasCoarse = hasCoarse,
            isLocationEnabled = gpsEnabled,
            hasBackground = hasBackground
        )
        if (!readyToFetch) return

        setupViewModel.setLocatingOrigin(true)
        try {
            val priority = if (hasFine) {
                Priority.PRIORITY_HIGH_ACCURACY
            } else {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            }
            val client = LocationServices.getFusedLocationProviderClient(context)
            val loc = suspendCancellableCoroutine<android.location.Location?> { cont ->
                try {
                    client.getCurrentLocation(priority, null)
                        .addOnSuccessListener { l ->
                            if (l != null) {
                                cont.resume(l)
                            } else {
                                client.lastLocation
                                    .addOnSuccessListener { last -> cont.resume(last) }
                                    .addOnFailureListener { cont.resume(null) }
                            }
                        }
                        .addOnFailureListener {
                            client.lastLocation
                                .addOnSuccessListener { last -> cont.resume(last) }
                                .addOnFailureListener { cont.resume(null) }
                        }
                } catch (_: SecurityException) {
                    cont.resume(null)
                }
            }
            if (loc != null) {
                val resolvedAddr = withContext(Dispatchers.IO) {
                    try {
                        @Suppress("DEPRECATION")
                        val results = Geocoder(context, Locale.getDefault())
                            .getFromLocation(loc.latitude, loc.longitude, 1)
                        results?.firstOrNull()?.getAddressLine(0)
                    } catch (_: Exception) {
                        null
                    }
                }
                val finalAddr = resolvedAddr
                    ?: String.format(Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
                setupViewModel.updateOrigin(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    address = finalAddr,
                    accuracyMeters = if (loc.hasAccuracy()) loc.accuracy else null
                )
            } else {
                setupViewModel.onOriginFetchFailed(
                    "Unable to get a GPS fix right now. Ensure you have a clear signal or tap Refresh GPS."
                )
            }
        } catch (_: SecurityException) {
            setupViewModel.evaluateLocationEnvironment(
                hasFine = PermissionUtils.hasPreciseLocationPermission(context),
                hasCoarse = PermissionUtils.hasCoarseLocationPermission(context),
                isLocationEnabled = RealLocationManager.isLocationEnabled(context),
                hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
            )
        } catch (_: Exception) {
            setupViewModel.onOriginFetchFailed(
                "Could not read device location. Please check Location Services and retry."
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        val shouldShowRationale = hostActivity?.let {
            PermissionUtils.shouldShowLocationRationale(it)
        } ?: false
        val shouldFetch = setupViewModel.onLocationPermissionResult(
            fineGranted = fineGranted,
            coarseGranted = coarseGranted,
            shouldShowRationale = shouldShowRationale,
            isLocationEnabled = RealLocationManager.isLocationEnabled(context),
            hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
        )
        if (shouldFetch) {
            scope.launch { fetchCurrentOriginGps() }
        }
    }

    // Separate runtime request for background location (Android 10+ policy: only after foreground granted)
    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        setupViewModel.onBackgroundPermissionResult(granted)
    }

    // Automatically re-check GPS/permissions and refresh location whenever returning from Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                setupViewModel.refreshEtaWithCurrentTime()
                val shouldFetch = setupViewModel.onReturnedFromSettings(
                    hasFine = PermissionUtils.hasPreciseLocationPermission(context),
                    hasCoarse = PermissionUtils.hasCoarseLocationPermission(context),
                    isLocationEnabled = RealLocationManager.isLocationEnabled(context),
                    hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
                )
                if (shouldFetch) {
                    scope.launch { fetchCurrentOriginGps() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val hasFine = PermissionUtils.hasPreciseLocationPermission(context)
        val hasCoarse = PermissionUtils.hasCoarseLocationPermission(context)
        val gpsEnabled = RealLocationManager.isLocationEnabled(context)
        val hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
        val ready = setupViewModel.evaluateLocationEnvironment(
            hasFine = hasFine,
            hasCoarse = hasCoarse,
            isLocationEnabled = gpsEnabled,
            hasBackground = hasBackground
        )
        if (ready) {
            fetchCurrentOriginGps()
        } else if (!hasFine && !hasCoarse && gpsEnabled && !uiState.hasRequestedForegroundOnce) {
            setupViewModel.markForegroundPermissionRequested()
            permissionLauncher.launch(PermissionUtils.REQUIRED_LOCATION_PERMISSIONS)
        }
    }

    // Keep ETA arrival clock synchronized with current device time while editing (no extra API calls)
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            setupViewModel.refreshEtaWithCurrentTime()
        }
    }

    val transitModes = listOf(
        TransitModeItem("Walk", Icons.AutoMirrored.Filled.DirectionsWalk),
        TransitModeItem("Auto / Cab", Icons.Default.LocalTaxi),
        TransitModeItem("Bus", Icons.Default.DirectionsBus),
        TransitModeItem("Train", Icons.Default.Train),
        TransitModeItem("Personal Car", Icons.Default.DirectionsCar)
    )

    fun submitJourney() {
        setupViewModel.setErrorMessage(null)
        if (!RealLocationManager.isLocationEnabled(context)) {
            setupViewModel.evaluateLocationEnvironment(
                hasFine = PermissionUtils.hasPreciseLocationPermission(context),
                hasCoarse = PermissionUtils.hasCoarseLocationPermission(context),
                isLocationEnabled = false,
                hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
            )
            setupViewModel.setErrorMessage(
                "Device GPS is disabled. Tap Enable Location to turn on Location Services."
            )
            return
        }
        if (!PermissionUtils.hasLocationPermission(context)) {
            if (uiState.gpsStatus == GpsStatus.PERMISSION_PERMANENTLY_DENIED) {
                PermissionUtils.openAppSettings(context)
            } else {
                permissionLauncher.launch(PermissionUtils.REQUIRED_LOCATION_PERMISSIONS)
            }
            return
        }

        // Validate destination BEFORE prompting for background location
        val validationError = setupViewModel.validateForSubmit()
        if (validationError != null) {
            setupViewModel.setErrorMessage(validationError)
            return
        }

        // Separate background-location rationale & request flow (never repeated after denial/cancel)
        val hasForeground = PermissionUtils.hasLocationPermission(context)
        val hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
        if (setupViewModel.shouldPromptForBackgroundLocation(
                hasForeground = hasForeground,
                hasBackground = hasBackground,
                sdkInt = Build.VERSION.SDK_INT
            )
        ) {
            setupViewModel.openBackgroundRationaleDialog()
            return
        }

        val dest = uiState.selectedDestination ?: return
        val cleanDestName = dest.toBackendName()
        val cleanDestAddr = dest.toBackendAddress()
        val cleanOrigin = uiState.originName.trim().ifBlank { "Starting Point" }.take(150)
        val cleanTitle = uiState.journeyTitle.trim()
            .ifBlank { "${uiState.selectedTransitMode} to $cleanDestName" }
            .take(150)

        scope.launch {
            setupViewModel.setStarting(true)
            if (uiState.originLat == null || uiState.originLng == null) {
                fetchCurrentOriginGps()
            }
            val latestState = setupViewModel.uiState.value
            val cleanOriginAddr = latestState.originAddress.trim().ifBlank {
                if (latestState.originLat != null && latestState.originLng != null) {
                    String.format(Locale.US, "%.5f, %.5f", latestState.originLat, latestState.originLng)
                } else {
                    cleanOrigin
                }
            }.take(255)

            val res = onCreateAndStartJourney(
                cleanTitle,
                cleanOrigin,
                cleanOriginAddr,
                latestState.originLat,
                latestState.originLng,
                cleanDestName,
                cleanDestAddr,
                dest.latitude,
                dest.longitude,
                setupViewModel.selectedEtaMinutesForSubmit()
            )
            setupViewModel.setStarting(false)
            res.onSuccess { journeyId ->
                onJourneyStarted(journeyId, cleanDestName)
            }.onFailure { err ->
                setupViewModel.setErrorMessage(
                    err.localizedMessage ?: "Failed to start journey on server."
                )
            }
        }
    }

    // Submit-based OpenStreetMap Nominatim search dialog
    if (uiState.isPickerOpen) {
        DestinationPickerDialog(
            uiState = uiState,
            onQueryChange = setupViewModel::onSearchQueryChanged,
            onSubmitSearch = setupViewModel::submitSearch,
            onClearQuery = setupViewModel::clearSearchQuery,
            onSelectSuggestion = setupViewModel::selectPlaceSuggestion,
            onRetrySearch = setupViewModel::retrySearch,
            onOpenMapPicker = setupViewModel::openMapPicker,
            onDismiss = setupViewModel::closeDestinationPicker
        )
    }

    // OpenStreetMap drag-to-pin dialog with Nominatim reverse geocoding
    if (uiState.isMapPickerOpen) {
        MapLocationPickerDialog(
            uiState = uiState,
            onMapCameraIdle = { lat, lng -> setupViewModel.onMapCameraIdle(lat, lng) },
            onRetryReverseGeocode = setupViewModel::retryMapPinReverseGeocode,
            onConfirmPin = setupViewModel::confirmMapPinDestination,
            onDismiss = setupViewModel::closeMapPicker
        )
    }

    // Background Location Rationale Dialog (shown only when needed; never a permanent inline banner)
    if (uiState.showBackgroundRationaleDialog) {
        val strategy = PermissionUtils.backgroundPermissionStrategy(Build.VERSION.SDK_INT)
        val explanation = if (strategy == BackgroundPermissionStrategy.SETTINGS_RATIONALE) {
            "To keep journey safety monitoring and route deviation alerts active when your screen is locked or you switch apps, JOURNEX needs background location access.\n\nOn the next screen, open Permissions → Location and select \"Allow all the time\"."
        } else {
            "To keep journey safety monitoring and route deviation alerts active when your screen is locked or you switch apps, JOURNEX needs background location access.\n\nTap Continue to open Android's location permission prompt."
        }
        AlertDialog(
            onDismissRequest = { setupViewModel.dismissBackgroundRationaleDialog() },
            title = {
                Text(
                    text = "Allow Background Location",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (setupViewModel.confirmBackgroundRationaleDialog(Build.VERSION.SDK_INT)) {
                            BackgroundPermissionStrategy.NATIVE_DIALOG -> {
                                backgroundPermissionLauncher.launch(
                                    PermissionUtils.BACKGROUND_LOCATION_PERMISSION
                                )
                            }
                            BackgroundPermissionStrategy.SETTINGS_RATIONALE -> {
                                PermissionUtils.openAppSettings(context)
                            }
                            BackgroundPermissionStrategy.NOT_REQUIRED -> Unit
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PurplePrimary)
                ) {
                    Text("Continue", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { setupViewModel.dismissBackgroundRationaleDialog() }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Permanently Denied Foreground Permission Dialog
    if (uiState.showOpenSettingsDialog) {
        AlertDialog(
            onDismissRequest = { setupViewModel.dismissOpenSettingsDialog() },
            title = {
                Text(
                    text = "Location Permission Required",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Location access was permanently denied. Open App Settings → Permissions → Location to allow JOURNEX to capture your starting point and monitor your journey safely.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        setupViewModel.dismissOpenSettingsDialog()
                        PermissionUtils.openAppSettings(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PurplePrimary)
                ) {
                    Text("Open Settings", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { setupViewModel.dismissOpenSettingsDialog() }) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    val colorScheme = MaterialTheme.colorScheme

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Start New Journey",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        },
        containerColor = colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = AppDimens.ScreenPaddingHorizontal)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            if (uiState.errorMessage != null) {
                ErrorState(
                    message = uiState.errorMessage!!,
                    onRetry = null
                )
            }

            // Step 1: Rapido-style Pickup (GPS Origin) & Drop (OpenStreetMap Nominatim) Card
            AppCard(
                internalPadding = 14.dp,
                containerColor = colorScheme.surface,
                borderColor = colorScheme.outline.copy(alpha = 0.7f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1. Route & Locations",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    StatusBadge(
                        text = when (uiState.gpsStatus) {
                            GpsStatus.READY_PRECISE -> "GPS Locked"
                            GpsStatus.READY_APPROXIMATE -> "Approximate GPS"
                            GpsStatus.LOCATING -> "Acquiring GPS"
                            GpsStatus.GPS_DISABLED -> "GPS Off"
                            GpsStatus.PERMISSION_PERMANENTLY_DENIED -> "Blocked"
                            GpsStatus.PERMISSION_DENIED, GpsStatus.PERMISSION_REQUIRED -> "Permission Needed"
                            GpsStatus.LOCATION_UNAVAILABLE -> "Retry GPS"
                            GpsStatus.CHECKING -> "Checking GPS"
                        },
                        containerColor = when (uiState.gpsStatus) {
                            GpsStatus.READY_PRECISE -> GuardianTeal.copy(alpha = 0.18f)
                            GpsStatus.READY_APPROXIMATE, GpsStatus.GPS_DISABLED,
                            GpsStatus.PERMISSION_PERMANENTLY_DENIED, GpsStatus.PERMISSION_DENIED,
                            GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_UNAVAILABLE ->
                                WarningAmber.copy(alpha = 0.18f)
                            else -> colorScheme.primaryContainer
                        },
                        contentColor = when (uiState.gpsStatus) {
                            GpsStatus.READY_PRECISE -> GuardianTeal
                            GpsStatus.READY_APPROXIMATE, GpsStatus.GPS_DISABLED,
                            GpsStatus.PERMISSION_PERMANENTLY_DENIED, GpsStatus.PERMISSION_DENIED,
                            GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_UNAVAILABLE ->
                                WarningAmber
                            else -> colorScheme.onPrimaryContainer
                        }
                    )
                }

                // Actionable GPS / Permission guidance banner (never silently stuck in Pending GPS)
                if (uiState.gpsStatus in listOf(
                        GpsStatus.GPS_DISABLED,
                        GpsStatus.PERMISSION_REQUIRED,
                        GpsStatus.PERMISSION_DENIED,
                        GpsStatus.PERMISSION_PERMANENTLY_DENIED,
                        GpsStatus.READY_APPROXIMATE,
                        GpsStatus.LOCATION_UNAVAILABLE
                    ) && uiState.gpsMessage != null
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = WarningAmber.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.55f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = when (uiState.gpsStatus) {
                                        GpsStatus.GPS_DISABLED -> Icons.Default.LocationOff
                                        GpsStatus.PERMISSION_PERMANENTLY_DENIED -> Icons.Default.Settings
                                        else -> Icons.Default.MyLocation
                                    },
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = uiState.gpsMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurface
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                when (uiState.gpsStatus) {
                                    GpsStatus.GPS_DISABLED -> {
                                        TextButton(onClick = { PermissionUtils.openLocationSettings(context) }) {
                                            Text(
                                                text = "Enable Location",
                                                color = WarningAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    GpsStatus.PERMISSION_PERMANENTLY_DENIED -> {
                                        TextButton(onClick = { PermissionUtils.openAppSettings(context) }) {
                                            Text(
                                                text = "Open App Settings",
                                                color = WarningAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    GpsStatus.PERMISSION_REQUIRED, GpsStatus.PERMISSION_DENIED -> {
                                        TextButton(onClick = {
                                            permissionLauncher.launch(PermissionUtils.REQUIRED_LOCATION_PERMISSIONS)
                                        }) {
                                            Text(
                                                text = "Allow Location",
                                                color = WarningAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    GpsStatus.READY_APPROXIMATE -> {
                                        TextButton(onClick = {
                                            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                                        }) {
                                            Text(
                                                text = "Enable Precise",
                                                color = WarningAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    GpsStatus.LOCATION_UNAVAILABLE -> {
                                        TextButton(onClick = { scope.launch { fetchCurrentOriginGps() } }) {
                                            Text(
                                                text = "Retry GPS",
                                                color = WarningAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Origin (Pickup) row — GPS preserved
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .width(20.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(GuardianTeal)
                                .border(2.dp, GuardianTeal.copy(alpha = 0.35f), CircleShape)
                        )
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .width(2.dp)
                                .height(38.dp)
                                .background(colorScheme.outline)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PICKUP (CURRENT GPS)",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = GuardianTeal,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = uiState.originName.ifBlank { "Current Location" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                uiState.isLocatingOrigin -> "Acquiring high-accuracy GPS fix..."
                                uiState.originAddress.isNotBlank() -> uiState.originAddress
                                else -> "Tap refresh below to capture your live location"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (uiState.isLocatingOrigin) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .size(20.dp),
                            strokeWidth = 2.dp,
                            color = GuardianTeal
                        )
                    }
                }

                // Destination (Drop) row — OpenStreetMap Nominatim search trigger
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .width(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "Destination",
                            tint = colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Surface(
                        onClick = { setupViewModel.openDestinationPicker() },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = AppDimens.MinTouchTarget),
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (uiState.selectedDestination != null) {
                                colorScheme.primary.copy(alpha = 0.6f)
                            } else {
                                colorScheme.outline
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val selected = uiState.selectedDestination
                                if (selected == null) {
                                    Text(
                                        text = "Where are you going?",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Search via OpenStreetMap or drop a pin",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    Text(
                                        text = "DROP LOCATION",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = 0.6.sp
                                        ),
                                        color = colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = selected.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search destination",
                                tint = colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Origin refresh & OpenStreetMap quick-pick actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecondaryButton(
                        text = if (uiState.isLocatingOrigin) "Locating..." else "Refresh GPS",
                        icon = Icons.Default.MyLocation,
                        enabled = !uiState.isLocatingOrigin,
                        contentColor = GuardianTeal,
                        borderColor = GuardianTeal.copy(alpha = 0.55f),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!RealLocationManager.isLocationEnabled(context)) {
                                setupViewModel.evaluateLocationEnvironment(
                                    hasFine = PermissionUtils.hasPreciseLocationPermission(context),
                                    hasCoarse = PermissionUtils.hasCoarseLocationPermission(context),
                                    isLocationEnabled = false,
                                    hasBackground = PermissionUtils.hasBackgroundLocationPermission(context)
                                )
                                PermissionUtils.openLocationSettings(context)
                            } else if (uiState.gpsStatus == GpsStatus.PERMISSION_PERMANENTLY_DENIED) {
                                PermissionUtils.openAppSettings(context)
                            } else if (PermissionUtils.hasLocationPermission(context)) {
                                scope.launch { fetchCurrentOriginGps() }
                            } else {
                                permissionLauncher.launch(PermissionUtils.REQUIRED_LOCATION_PERMISSIONS)
                            }
                        }
                    )
                    SecondaryButton(
                        text = "Pick on Map",
                        icon = Icons.Default.Map,
                        contentColor = colorScheme.primary,
                        borderColor = colorScheme.primary.copy(alpha = 0.5f),
                        modifier = Modifier.weight(1f),
                        onClick = { setupViewModel.openMapPicker() }
                    )
                }
            }

            // Selected Destination Card + OSRM Route Preview
            uiState.selectedDestination?.let { destination ->
                SelectedDestinationCard(
                    destination = destination,
                    routeDistanceKm = uiState.selectedRouteDistanceKm,
                    isLoadingRoute = uiState.isLoadingRoutePreview,
                    straightLineDistanceKm = uiState.straightLineDistanceKm,
                    onChangeDestination = { setupViewModel.openDestinationPicker() }
                )

                val oLat = uiState.originLat
                val oLng = uiState.originLng
                if (oLat != null && oLng != null) {
                    OsmRoutePreviewCard(
                        originLat = oLat,
                        originLng = oLng,
                        destLat = destination.latitude,
                        destLng = destination.longitude,
                        routePreview = uiState.routePreview,
                        isLoading = uiState.isLoadingRoutePreview,
                        errorMessage = uiState.routePreviewError,
                        onRetryRoute = setupViewModel::retryRoutePreview,
                        routeAlternatives = uiState.routeAlternatives,
                        selectedRouteIndex = uiState.selectedRouteIndex,
                        onSelectRouteAlternative = setupViewModel::selectRouteAlternative,
                        summaryOverrideText = uiState.etaResult?.let {
                            "${it.formattedDistance} • ${it.formattedDuration}"
                        },
                        transitMode = uiState.selectedTransitMode
                    )
                }
            }

            // Optional Trip Label Card
            AppCard(
                internalPadding = 14.dp,
                containerColor = colorScheme.surface,
                borderColor = colorScheme.outline.copy(alpha = 0.7f)
            ) {
                OutlinedTextField(
                    value = uiState.journeyTitle,
                    onValueChange = setupViewModel::updateJourneyTitle,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Trip Label (Optional)", style = MaterialTheme.typography.bodySmall) },
                    placeholder = { Text("e.g. Evening College Commute") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colorScheme.primary,
                        unfocusedBorderColor = colorScheme.outline,
                        focusedTextColor = colorScheme.onSurface,
                        unfocusedTextColor = colorScheme.onSurface
                    )
                )
            }

            // Step 2: Transit Mode Selection (all 5 modes preserved)
            AppCard(
                internalPadding = 14.dp,
                containerColor = colorScheme.surface,
                borderColor = colorScheme.outline.copy(alpha = 0.7f)
            ) {
                Text(
                    text = "2. Select Transit Mode",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    transitModes.chunked(3).forEach { rowModes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowModes.forEach { mode ->
                                val isSelected = uiState.selectedTransitMode == mode.name
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isSelected) {
                                                colorScheme.primaryContainer
                                            } else {
                                                colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                            }
                                        )
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                colorScheme.primary
                                            } else {
                                                colorScheme.outline.copy(alpha = 0.5f)
                                            },
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable { setupViewModel.selectTransitMode(mode.name) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = mode.icon,
                                            contentDescription = mode.name,
                                            tint = if (isSelected) {
                                                colorScheme.onPrimaryContainer
                                            } else {
                                                colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = mode.name,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isSelected) {
                                                colorScheme.onPrimaryContainer
                                            } else {
                                                colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (rowModes.size < 3) {
                                repeat(3 - rowModes.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Step 3: Dynamic Expected Arrival Time (ETA) Card
            val etaInfo = uiState.etaResult
            AppCard(
                internalPadding = 14.dp,
                containerColor = colorScheme.surface,
                borderColor = colorScheme.outline.copy(alpha = 0.7f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "3. Expected Arrival Time (ETA)",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                    StatusBadge(
                        text = when {
                            uiState.isManualEtaOverride -> "MANUAL ETA"
                            uiState.isLoadingRoutePreview -> "CALCULATING"
                            uiState.routeUnavailableForMode -> "MANUAL ONLY"
                            uiState.routePreviewError != null -> "ROUTE ERROR"
                            etaInfo != null -> "AUTO ETA"
                            else -> "PENDING ROUTE"
                        },
                        containerColor = when {
                            uiState.isManualEtaOverride -> WarningAmber.copy(alpha = 0.18f)
                            uiState.routePreviewError != null && !uiState.routeUnavailableForMode ->
                                MaterialTheme.colorScheme.errorContainer
                            etaInfo != null -> GuardianTeal.copy(alpha = 0.18f)
                            else -> colorScheme.primaryContainer
                        },
                        contentColor = when {
                            uiState.isManualEtaOverride -> WarningAmber
                            uiState.routePreviewError != null && !uiState.routeUnavailableForMode ->
                                MaterialTheme.colorScheme.error
                            etaInfo != null -> GuardianTeal
                            else -> colorScheme.onPrimaryContainer
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                when {
                    uiState.isLoadingRoutePreview -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colorScheme.primary
                            )
                            Text(
                                text = "Calculating route distance, duration & ETA...",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    uiState.routePreviewError != null && !uiState.isManualEtaOverride -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = WarningAmber.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = uiState.routePreviewError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!uiState.routeUnavailableForMode) {
                                    TextButton(onClick = setupViewModel::retryRoutePreview) {
                                        Text(
                                            text = "Retry",
                                            color = colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    etaInfo != null && !uiState.isManualEtaOverride -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.primaryContainer.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(
                                            text = "ARRIVAL",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = etaInfo.formattedArrivalTime,
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = GuardianTeal
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "DURATION",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = etaInfo.formattedDuration,
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "DISTANCE",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = etaInfo.formattedDistance,
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        )
                                    }
                                }
                                Text(
                                    text = "${etaInfo.profileDisclaimer} Updated ${etaInfo.formattedCalculatedAt}.",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    uiState.isManualEtaOverride -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = WarningAmber.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Manual: ${uiState.etaMinutes.toInt()} min" +
                                            (uiState.manualArrivalTimeLabel?.let { " • Arrive $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface
                                    )
                                    if (uiState.autoEtaSuggestedMinutes != null) {
                                        Text(
                                            text = "Route estimate: ${uiState.autoEtaSuggestedMinutes!!.toInt()} min (not overwritten)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (etaInfo != null) {
                                    TextButton(onClick = setupViewModel::resetToAutoEta) {
                                        Text(
                                            text = "Use Auto ETA",
                                            color = colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "Select pickup GPS and destination to automatically calculate route distance, duration, and arrival time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (uiState.isManualEtaOverride) "Adjust Manual Duration" else "Override Manually (Optional)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${uiState.etaMinutes.toInt()} min",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.primary
                    )
                }

                Slider(
                    value = uiState.etaMinutes.coerceIn(5f, 240f),
                    onValueChange = setupViewModel::updateEtaMinutes,
                    valueRange = 5f..240f,
                    colors = SliderDefaults.colors(
                        thumbColor = colorScheme.primary,
                        activeTrackColor = colorScheme.primary,
                        inactiveTrackColor = colorScheme.outline
                    )
                )

                Text(
                    text = "JOURNEX monitors route adherence and flags delay alerts if travel extends beyond your selected arrival time.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            PrimaryButton(
                text = if (uiState.isStarting) "Starting Journey..." else "Start Journey Monitoring",
                icon = Icons.Default.PlayArrow,
                containerColor = PurplePrimary,
                isLoading = uiState.isStarting,
                enabled = !uiState.isStarting,
                onClick = { submitJourney() }
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SelectedDestinationCard(
    destination: SelectedDestination,
    routeDistanceKm: Double?,
    isLoadingRoute: Boolean,
    straightLineDistanceKm: Double?,
    onChangeDestination: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    AppCard(
        internalPadding = 14.dp,
        containerColor = colorScheme.primaryContainer.copy(alpha = 0.35f),
        borderColor = colorScheme.primary.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = GuardianTeal,
                    modifier = Modifier.size(16.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (destination.source == DestinationSource.MAP_PIN) {
                            "Pinned Map Destination"
                        } else {
                            "Selected Destination"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = destination.provider,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            TextButton(
                onClick = onChangeDestination,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .wrapContentWidth()
                    .defaultMinSize(minHeight = 36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.EditLocationAlt,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Change",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = destination.name,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            fontWeight = FontWeight.Bold,
            color = colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = destination.formattedAddress,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            color = colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = colorScheme.outline.copy(alpha = 0.4f))
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusBadge(
                text = String.format(
                    Locale.US,
                    "%.5f, %.5f",
                    destination.latitude,
                    destination.longitude
                ),
                containerColor = GuardianTeal.copy(alpha = 0.16f),
                contentColor = GuardianTeal
            )

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                modifier = Modifier.wrapContentWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Route,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = when {
                        isLoadingRoute -> "Route: …"
                        routeDistanceKm != null -> String.format(Locale.US, "Route: %.1f km", routeDistanceKm)
                        else -> "Route: —"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (straightLineDistanceKm != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = String.format(
                    Locale.US,
                    "Straight-line distance: %.1f km (direct, not road route)",
                    straightLineDistanceKm
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = colorScheme.onSurfaceVariant
            )
        }

        if (destination.placeId.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (destination.source == DestinationSource.GOOGLE_GEOCODING) {
                    "Ref: ${destination.placeId}"
                } else {
                    "OSM Ref: ${destination.placeId}"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Route deviation threshold: ${JourneySetupViewModel.ROUTE_DEVIATION_THRESHOLD_METERS} m (1 valid GPS fix, accuracy ≤ 50 m).",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = colorScheme.onSurfaceVariant
        )
    }
}

private data class TransitModeItem(val name: String, val icon: ImageVector)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
