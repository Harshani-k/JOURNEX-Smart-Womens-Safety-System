package com.journex.safety.ui.screens.journey

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.remote.model.DestinationSource
import com.journex.safety.data.remote.model.PlaceSuggestion
import com.journex.safety.data.remote.model.RoutePreview
import com.journex.safety.data.remote.model.SelectedDestination
import com.journex.safety.data.repository.DestinationLocationDataSource
import com.journex.safety.data.repository.OsmGeocodingRepository
import com.journex.safety.domain.EtaCalculationResult
import com.journex.safety.domain.EtaCalculator
import com.journex.safety.domain.TransitRoutingSupport
import com.journex.safety.utils.BackgroundPermissionStrategy
import com.journex.safety.utils.PermissionUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

enum class GpsStatus {
    CHECKING,
    READY_PRECISE,
    READY_APPROXIMATE,
    LOCATING,
    GPS_DISABLED,
    PERMISSION_REQUIRED,
    PERMISSION_DENIED,
    PERMISSION_PERMANENTLY_DENIED,
    LOCATION_UNAVAILABLE
}

data class JourneySetupUiState(
    // Origin (GPS)
    val originName: String = "Current Location",
    val originAddress: String = "",
    val originLat: Double? = null,
    val originLng: Double? = null,
    val originAccuracyMeters: Float? = null,
    val isLocatingOrigin: Boolean = false,
    val gpsStatus: GpsStatus = GpsStatus.CHECKING,
    val gpsMessage: String? = null,
    val hasApproximateOnlyPermission: Boolean = false,
    val hasBackgroundPermission: Boolean = true,
    val hasRequestedForegroundOnce: Boolean = false,
    val showBackgroundRationaleDialog: Boolean = false,
    val showOpenSettingsDialog: Boolean = false,
    val hasPromptedOrDismissedBackground: Boolean = false,
    val backgroundPermissionDenied: Boolean = false,

    // Destination (OpenStreetMap Nominatim / Map Pin)
    val selectedDestination: SelectedDestination? = null,
    val isPickerOpen: Boolean = false,
    val isMapPickerOpen: Boolean = false,
    val searchQuery: String = "",
    val suggestions: List<PlaceSuggestion> = emptyList(),
    val isSearchingPlaces: Boolean = false,
    val searchError: String? = null,
    val hasSearched: Boolean = false,

    // Map Pin Picker
    val mapPinPreview: SelectedDestination? = null,
    val isResolvingMapPin: Boolean = false,
    val mapPinError: String? = null,
    val lastPinnedLat: Double? = null,
    val lastPinnedLng: Double? = null,

    // OSRM Route Preview & Dynamic ETA
    val routePreview: RoutePreview? = null,
    val routeAlternatives: List<RoutePreview> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val isLoadingRoutePreview: Boolean = false,
    val routePreviewError: String? = null,
    val routeUnavailableForMode: Boolean = false,
    val etaResult: EtaCalculationResult? = null,
    val isManualEtaOverride: Boolean = false,
    val manualEtaMinutes: Float? = null,
    val autoEtaSuggestedMinutes: Float? = null,
    val manualArrivalTimeLabel: String? = null,

    // Journey options
    val journeyTitle: String = "",
    val selectedTransitMode: String = "Auto / Cab",
    val etaMinutes: Float = 25f,
    val isStarting: Boolean = false,
    val errorMessage: String? = null
) {
    /**
     * Direct geographic (Haversine) distance between pickup and destination coordinates.
     * NOTE: This is NOT the OSRM road route distance and NOT the 300 m route deviation threshold.
     */
    val straightLineDistanceKm: Double?
        get() {
            val sLat = originLat ?: return null
            val sLng = originLng ?: return null
            val dest = selectedDestination ?: return null
            if (!dest.hasValidCoordinates()) return null
            return OsmGeocodingRepository.computeCorridorDistanceKm(
                sLat, sLng, dest.latitude, dest.longitude
            )
        }

    /**
     * Authoritative OSRM road route distance in km from the selected route response (`distanceMeters / 1000.0`).
     * Returns null when route data is loading, failed, or unavailable.
     */
    val selectedRouteDistanceKm: Double?
        get() = routePreview?.let { EtaCalculator.metersToKm(it.distanceMeters) }
}

class JourneySetupViewModel(
    private val locationDataSource: DestinationLocationDataSource,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(JourneySetupUiState())
    val uiState: StateFlow<JourneySetupUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var reverseGeocodeJob: Job? = null
    private var routePreviewJob: Job? = null
    private var lastSearchSubmittedAtMs: Long = 0L
    private var lastSearchSubmittedQuery: String = ""
    private var activeSearchRequestId: Long = 0L
    private var activeRouteRequestId: Long = 0L
    private var inFlightRouteKey: String? = null
    private var lastResolvedRouteKey: String? = null

    fun setLocatingOrigin(isLocating: Boolean) {
        _uiState.update {
            it.copy(
                isLocatingOrigin = isLocating,
                gpsStatus = if (isLocating) GpsStatus.LOCATING else it.gpsStatus
            )
        }
    }

    /**
     * Evaluates device GPS hardware and runtime permissions into a clear, actionable state.
     * Returns true when the caller should immediately acquire the current origin location.
     */
    fun evaluateLocationEnvironment(
        hasFine: Boolean,
        hasCoarse: Boolean,
        isLocationEnabled: Boolean,
        hasBackground: Boolean
    ): Boolean {
        val hasAnyPermission = hasFine || hasCoarse
        val approximateOnly = !hasFine && hasCoarse

        if (!isLocationEnabled) {
            _uiState.update {
                it.copy(
                    gpsStatus = GpsStatus.GPS_DISABLED,
                    gpsMessage = "Device GPS/Location is turned off. Enable Location Services to capture your pickup point and monitor your route.",
                    isLocatingOrigin = false,
                    hasApproximateOnlyPermission = approximateOnly,
                    hasBackgroundPermission = hasBackground
                )
            }
            return false
        }

        if (!hasAnyPermission) {
            _uiState.update { state ->
                val status = if (state.gpsStatus == GpsStatus.PERMISSION_PERMANENTLY_DENIED) {
                    GpsStatus.PERMISSION_PERMANENTLY_DENIED
                } else if (state.gpsStatus == GpsStatus.PERMISSION_DENIED) {
                    GpsStatus.PERMISSION_DENIED
                } else {
                    GpsStatus.PERMISSION_REQUIRED
                }
                state.copy(
                    gpsStatus = status,
                    gpsMessage = when (status) {
                        GpsStatus.PERMISSION_PERMANENTLY_DENIED ->
                            "Location permission is blocked in system settings. Open App Settings and allow Location so JOURNEX can track your journey."
                        GpsStatus.PERMISSION_DENIED ->
                            "Location permission was denied. Allow location access to capture your starting point and enable route safety monitoring."
                        else ->
                            "Location permission is required to capture your starting point and monitor your journey."
                    },
                    isLocatingOrigin = false,
                    hasApproximateOnlyPermission = false,
                    hasBackgroundPermission = false
                )
            }
            return false
        }

        _uiState.update {
            it.copy(
                hasApproximateOnlyPermission = approximateOnly,
                hasBackgroundPermission = hasBackground,
                gpsMessage = if (approximateOnly) {
                    "Approximate location is active. Enable Precise Location for accurate 300m route corridor monitoring."
                } else {
                    null
                },
                gpsStatus = if (it.originLat != null && it.originLng != null) {
                    if (approximateOnly) GpsStatus.READY_APPROXIMATE else GpsStatus.READY_PRECISE
                } else {
                    GpsStatus.LOCATING
                }
            )
        }
        return true
    }

    fun markForegroundPermissionRequested() {
        _uiState.update { it.copy(hasRequestedForegroundOnce = true) }
    }

    /**
     * Handles the runtime result of requesting ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION.
     * Returns true when origin location should be fetched immediately.
     */
    fun onLocationPermissionResult(
        fineGranted: Boolean,
        coarseGranted: Boolean,
        shouldShowRationale: Boolean,
        isLocationEnabled: Boolean,
        hasBackground: Boolean
    ): Boolean {
        val hasAny = fineGranted || coarseGranted
        if (!hasAny) {
            val status = if (shouldShowRationale) {
                GpsStatus.PERMISSION_DENIED
            } else {
                GpsStatus.PERMISSION_PERMANENTLY_DENIED
            }
            val message = if (status == GpsStatus.PERMISSION_PERMANENTLY_DENIED) {
                "Location permission is permanently denied. Open App Settings and enable Location for JOURNEX."
            } else {
                "Location permission was denied. Allow location access to capture your starting GPS location and monitor your route safely."
            }
            _uiState.update {
                it.copy(
                    gpsStatus = status,
                    gpsMessage = message,
                    showOpenSettingsDialog = status == GpsStatus.PERMISSION_PERMANENTLY_DENIED,
                    isLocatingOrigin = false,
                    hasApproximateOnlyPermission = false,
                    hasBackgroundPermission = false,
                    hasRequestedForegroundOnce = true
                )
            }
            return false
        }

        _uiState.update {
            it.copy(
                hasRequestedForegroundOnce = true,
                showOpenSettingsDialog = false,
                hasApproximateOnlyPermission = !fineGranted && coarseGranted,
                hasBackgroundPermission = hasBackground,
                errorMessage = null
            )
        }
        return evaluateLocationEnvironment(
            hasFine = fineGranted,
            hasCoarse = coarseGranted,
            isLocationEnabled = isLocationEnabled,
            hasBackground = hasBackground
        )
    }

    /**
     * Checks whether a background-location rationale dialog should be presented
     * BEFORE requesting ACCESS_BACKGROUND_LOCATION (strictly after foreground granted).
     * Does NOT repeatedly prompt after the user has already denied or cancelled.
     */
    fun shouldPromptForBackgroundLocation(
        hasForeground: Boolean,
        hasBackground: Boolean,
        sdkInt: Int
    ): Boolean {
        if (!hasForeground || hasBackground) return false
        val strategy = PermissionUtils.backgroundPermissionStrategy(sdkInt)
        if (strategy == BackgroundPermissionStrategy.NOT_REQUIRED) return false
        return !_uiState.value.hasPromptedOrDismissedBackground
    }

    fun openBackgroundRationaleDialog() {
        _uiState.update { it.copy(showBackgroundRationaleDialog = true) }
    }

    fun confirmBackgroundRationaleDialog(sdkInt: Int): BackgroundPermissionStrategy {
        _uiState.update {
            it.copy(
                showBackgroundRationaleDialog = false,
                hasPromptedOrDismissedBackground = true
            )
        }
        return PermissionUtils.backgroundPermissionStrategy(sdkInt)
    }

    fun dismissBackgroundRationaleDialog() {
        _uiState.update {
            it.copy(
                showBackgroundRationaleDialog = false,
                hasPromptedOrDismissedBackground = true,
                backgroundPermissionDenied = true
            )
        }
    }

    fun dismissOpenSettingsDialog() {
        _uiState.update { it.copy(showOpenSettingsDialog = false) }
    }

    fun onBackgroundPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                hasBackgroundPermission = granted,
                backgroundPermissionDenied = !granted,
                hasPromptedOrDismissedBackground = true,
                showBackgroundRationaleDialog = false
            )
        }
    }

    /**
     * Called when returning from Android Location Settings or App Settings.
     * Clears any previous permanently-denied state if permission was granted in settings,
     * and returns true when origin location should automatically refresh.
     */
    fun onReturnedFromSettings(
        hasFine: Boolean,
        hasCoarse: Boolean,
        isLocationEnabled: Boolean,
        hasBackground: Boolean
    ): Boolean {
        if (hasFine || hasCoarse) {
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    showOpenSettingsDialog = false,
                    backgroundPermissionDenied = if (hasBackground) false else it.backgroundPermissionDenied,
                    gpsStatus = if (!isLocationEnabled) GpsStatus.GPS_DISABLED else GpsStatus.LOCATING
                )
            }
        }
        return evaluateLocationEnvironment(
            hasFine = hasFine,
            hasCoarse = hasCoarse,
            isLocationEnabled = isLocationEnabled,
            hasBackground = hasBackground
        )
    }

    fun onOriginFetchFailed(reason: String) {
        _uiState.update {
            it.copy(
                isLocatingOrigin = false,
                gpsStatus = GpsStatus.LOCATION_UNAVAILABLE,
                gpsMessage = reason
            )
        }
    }

    fun updateOrigin(
        latitude: Double,
        longitude: Double,
        address: String,
        accuracyMeters: Float? = null
    ) {
        val prevLat = _uiState.value.originLat
        val prevLng = _uiState.value.originLng
        val movedSignificantly = if (prevLat != null && prevLng != null) {
            OsmGeocodingRepository.computeCorridorDistanceKm(
                prevLat, prevLng, latitude, longitude
            ) >= ORIGIN_REFRESH_THRESHOLD_KM
        } else {
            true
        }
        _uiState.update { state ->
            val approx = state.hasApproximateOnlyPermission
            state.copy(
                originLat = latitude,
                originLng = longitude,
                originAddress = address,
                originAccuracyMeters = accuracyMeters,
                isLocatingOrigin = false,
                gpsStatus = if (approx) GpsStatus.READY_APPROXIMATE else GpsStatus.READY_PRECISE,
                gpsMessage = if (approx) {
                    "Approximate location is active. Enable Precise Location for accurate 300m route corridor monitoring."
                } else {
                    null
                },
                errorMessage = null
            )
        }
        // Recalculate route & ETA when origin arrives or moves meaningfully (>= 50m).
        if (_uiState.value.selectedDestination != null && movedSignificantly) {
            fetchRoutePreview(force = false)
        }
    }

    fun updateJourneyTitle(title: String) {
        _uiState.update { it.copy(journeyTitle = title) }
    }

    fun selectTransitMode(mode: String) {
        val changed = _uiState.value.selectedTransitMode != mode
        _uiState.update { it.copy(selectedTransitMode = mode) }
        if (changed) {
            val state = _uiState.value
            if (state.selectedDestination != null && state.originLat != null && state.originLng != null) {
                fetchRoutePreview(force = true)
            } else if (EtaCalculator.resolveTransitSupport(mode) == TransitRoutingSupport.UNSUPPORTED) {
                _uiState.update {
                    it.copy(
                        routePreview = null,
                        routeAlternatives = emptyList(),
                        selectedRouteIndex = 0,
                        etaResult = null,
                        routeUnavailableForMode = true,
                        routePreviewError = "Live rail ETA is unavailable without a transit timetable provider. Select your expected arrival time manually."
                    )
                }
            } else {
                _uiState.update { it.copy(routeUnavailableForMode = false) }
            }
        }
    }

    /**
     * Marks ETA as manually overridden by the user.
     * Automatic route refreshes will NEVER silently overwrite this manual value.
     */
    fun updateEtaMinutes(minutes: Float) {
        val clamped = minutes.coerceIn(5f, 240f)
        val nowMs = clockMillis()
        val arrivalMs = nowMs + (clamped.roundToInt() * 60_000L)
        val label = EtaCalculator.formatArrivalTimestamp(arrivalMs, nowMs, zoneIdProvider())
        _uiState.update {
            it.copy(
                etaMinutes = clamped,
                isManualEtaOverride = true,
                manualEtaMinutes = clamped,
                manualArrivalTimeLabel = label,
                autoEtaSuggestedMinutes = it.etaResult?.durationMinutes?.toFloat()
            )
        }
    }

    /**
     * Clears any manual ETA override and reapplies the currently active route's calculated ETA.
     */
    fun resetToAutoEta() {
        val activeRoute = _uiState.value.routePreview ?: run {
            _uiState.update {
                it.copy(
                    isManualEtaOverride = false,
                    manualEtaMinutes = null,
                    manualArrivalTimeLabel = null,
                    autoEtaSuggestedMinutes = null
                )
            }
            return
        }
        val recalculated = EtaCalculator.calculate(
            route = activeRoute,
            transitMode = _uiState.value.selectedTransitMode,
            nowMs = clockMillis(),
            zoneId = zoneIdProvider()
        )
        _uiState.update {
            it.copy(
                isManualEtaOverride = false,
                manualEtaMinutes = null,
                manualArrivalTimeLabel = null,
                autoEtaSuggestedMinutes = null,
                etaResult = recalculated,
                etaMinutes = recalculated?.durationMinutes?.toFloat()?.coerceIn(5f, 240f) ?: it.etaMinutes
            )
        }
    }

    /**
     * Switches to an alternative route returned by OSRM and immediately recalculates ETA.
     * Respects manual ETA override if active.
     */
    fun selectRouteAlternative(index: Int) {
        val alternatives = _uiState.value.routeAlternatives
        if (index !in alternatives.indices) return
        val chosen = alternatives[index]
        applySelectedRoute(chosen, index, alternatives)
    }

    /**
     * Refreshes the displayed arrival time using the current device time without making
     * an unnecessary network call. Keeps countdown and arrival time consistent.
     */
    fun refreshEtaWithCurrentTime() {
        val state = _uiState.value
        val nowMs = clockMillis()
        val zone = zoneIdProvider()
        val activeRoute = state.routePreview

        val updatedEta = if (activeRoute != null) {
            EtaCalculator.calculate(
                route = activeRoute,
                transitMode = state.selectedTransitMode,
                nowMs = nowMs,
                zoneId = zone
            )
        } else {
            null
        }

        val updatedManualLabel = if (state.isManualEtaOverride && state.manualEtaMinutes != null) {
            val arrivalMs = nowMs + (state.manualEtaMinutes.roundToInt() * 60_000L)
            EtaCalculator.formatArrivalTimestamp(arrivalMs, nowMs, zone)
        } else {
            null
        }

        _uiState.update {
            it.copy(
                etaResult = updatedEta,
                manualArrivalTimeLabel = updatedManualLabel,
                autoEtaSuggestedMinutes = if (it.isManualEtaOverride) {
                    updatedEta?.durationMinutes?.toFloat()
                } else {
                    null
                },
                etaMinutes = if (!it.isManualEtaOverride && updatedEta != null) {
                    updatedEta.durationMinutes.toFloat().coerceIn(5f, 240f)
                } else {
                    it.etaMinutes
                }
            )
        }
    }

    fun selectedEtaMinutesForSubmit(): Int {
        val state = _uiState.value
        return when {
            state.isManualEtaOverride && state.manualEtaMinutes != null ->
                state.manualEtaMinutes.roundToInt().coerceIn(5, 720)
            state.etaResult != null ->
                state.etaResult.durationMinutes.coerceIn(5, 720)
            else ->
                state.etaMinutes.roundToInt().coerceIn(5, 720)
        }
    }

    fun setErrorMessage(message: String?) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun setStarting(starting: Boolean) {
        _uiState.update { it.copy(isStarting = starting) }
    }

    fun openDestinationPicker() {
        _uiState.update {
            it.copy(
                isPickerOpen = true,
                searchError = null,
                errorMessage = null
            )
        }
    }

    fun closeDestinationPicker() {
        searchDebounceJob?.cancel()
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                isPickerOpen = false,
                isSearchingPlaces = false
            )
        }
    }

    /**
     * Updates query text and triggers a debounced search (650ms) when >= 3 characters are entered.
     */
    fun onSearchQueryChanged(query: String) {
        searchDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                searchError = null,
                suggestions = if (query.isBlank()) emptyList() else state.suggestions,
                hasSearched = if (query.isBlank()) false else state.hasSearched
            )
        }
        if (query.trim().length >= 3) {
            searchDebounceJob = viewModelScope.launch {
                kotlinx.coroutines.delay(TYPING_DEBOUNCE_MS)
                submitSearch()
            }
        }
    }

    /**
     * Search against OpenStreetMap Nominatim (invoked by debounced typing or explicit Search tap).
     * Applies a short double-submit cooldown alongside the repository's 1.1s rate limiter.
     */
    fun submitSearch(force: Boolean = false) {
        searchDebounceJob?.cancel()
        val trimmed = _uiState.value.searchQuery.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(
                    searchError = "Enter at least 2 characters, then tap Search.",
                    suggestions = emptyList(),
                    isSearchingPlaces = false,
                    hasSearched = false
                )
            }
            return
        }

        val now = System.currentTimeMillis()
        if (!force &&
            lastSearchSubmittedAtMs > 0L &&
            trimmed.equals(lastSearchSubmittedQuery, ignoreCase = true) &&
            (now - lastSearchSubmittedAtMs) < SUBMIT_DEBOUNCE_MS
        ) {
            return
        }
        lastSearchSubmittedAtMs = now
        lastSearchSubmittedQuery = trimmed

        searchJob?.cancel()
        val requestId = ++activeSearchRequestId
        searchJob = viewModelScope.launch {
            // Clear stale previous results immediately when starting a new search.
            _uiState.update {
                it.copy(
                    suggestions = emptyList(),
                    hasSearched = false,
                    isSearchingPlaces = true,
                    searchError = null
                )
            }
            val state = _uiState.value
            val result = locationDataSource.searchPlaces(
                query = trimmed,
                originLat = state.originLat,
                originLng = state.originLng
            )
            // Ignore stale results if a newer search started while this request was in flight.
            if (requestId != activeSearchRequestId) return@launch

            result.onSuccess { predictions ->
                _uiState.update {
                    it.copy(
                        suggestions = predictions,
                        isSearchingPlaces = false,
                        hasSearched = true,
                        searchError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        suggestions = emptyList(),
                        isSearchingPlaces = false,
                        hasSearched = false,
                        searchError = err.localizedMessage
                            ?: "Unable to search OpenStreetMap right now. Please retry."
                    )
                }
            }
        }
    }

    fun retrySearch() {
        submitSearch(force = true)
    }

    fun clearSearchQuery() {
        searchDebounceJob?.cancel()
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = "",
                suggestions = emptyList(),
                isSearchingPlaces = false,
                hasSearched = false,
                searchError = null
            )
        }
    }

    /**
     * Nominatim search results already contain real latitude & longitude, so no extra
     * round-trip request is needed on selection.
     */
    fun selectPlaceSuggestion(suggestion: PlaceSuggestion) {
        val source = when (suggestion.provider) {
            PlaceSuggestion.PROVIDER_PHOTON -> DestinationSource.PHOTON
            PlaceSuggestion.PROVIDER_GOOGLE -> DestinationSource.GOOGLE_GEOCODING
            else -> DestinationSource.NOMINATIM
        }
        val selected = SelectedDestination(
            name = suggestion.primaryText,
            formattedAddress = suggestion.fullText,
            latitude = suggestion.latitude,
            longitude = suggestion.longitude,
            placeId = suggestion.placeId,
            source = source,
            provider = suggestion.provider
        )
        if (!selected.hasValidCoordinates()) {
            _uiState.update {
                it.copy(searchError = "Selected location has invalid coordinates. Please choose another result.")
            }
            return
        }
        _uiState.update {
            it.copy(
                selectedDestination = selected,
                isPickerOpen = false,
                searchQuery = "",
                suggestions = emptyList(),
                hasSearched = false,
                searchError = null,
                errorMessage = null,
                routePreview = null,
                routeAlternatives = emptyList(),
                selectedRouteIndex = 0,
                etaResult = null,
                routePreviewError = null,
                routeUnavailableForMode = false
            )
        }
        fetchRoutePreview(force = true)
    }

    fun openMapPicker() {
        _uiState.update {
            it.copy(
                isMapPickerOpen = true,
                mapPinError = null,
                errorMessage = null
            )
        }
    }

    fun closeMapPicker() {
        reverseGeocodeJob?.cancel()
        _uiState.update {
            it.copy(
                isMapPickerOpen = false,
                isResolvingMapPin = false,
                mapPinError = null
            )
        }
    }

    /**
     * Schedules reverse geocoding after the user stops panning the map for [MAP_SETTLE_DELAY_MS]
     * to avoid spamming Nominatim during gestures.
     */
    fun onMapCameraIdle(latitude: Double, longitude: Double, immediate: Boolean = false) {
        reverseGeocodeJob?.cancel()
        _uiState.update {
            it.copy(
                lastPinnedLat = latitude,
                lastPinnedLng = longitude,
                mapPinError = null
            )
        }
        reverseGeocodeJob = viewModelScope.launch {
            if (!immediate) {
                delay(MAP_SETTLE_DELAY_MS)
            }
            _uiState.update { it.copy(isResolvingMapPin = true, mapPinError = null) }
            val result = locationDataSource.reverseGeocode(latitude, longitude)
            result.onSuccess { place ->
                _uiState.update {
                    it.copy(
                        mapPinPreview = place,
                        isResolvingMapPin = false,
                        mapPinError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        mapPinPreview = null,
                        isResolvingMapPin = false,
                        mapPinError = err.localizedMessage
                            ?: "Unable to resolve address for this pin."
                    )
                }
            }
        }
    }

    fun retryMapPinReverseGeocode() {
        val state = _uiState.value
        val lat = state.lastPinnedLat ?: return
        val lng = state.lastPinnedLng ?: return
        onMapCameraIdle(lat, lng, immediate = true)
    }

    fun confirmMapPinDestination() {
        val pin = _uiState.value.mapPinPreview ?: return
        if (!pin.hasValidCoordinates()) {
            _uiState.update { it.copy(mapPinError = "Please select a valid location on the map.") }
            return
        }
        _uiState.update {
            it.copy(
                selectedDestination = pin,
                isMapPickerOpen = false,
                isPickerOpen = false,
                searchQuery = "",
                suggestions = emptyList(),
                hasSearched = false,
                mapPinError = null,
                errorMessage = null,
                routePreview = null,
                routeAlternatives = emptyList(),
                selectedRouteIndex = 0,
                etaResult = null,
                routePreviewError = null,
                routeUnavailableForMode = false
            )
        }
        fetchRoutePreview(force = true)
    }

    private fun buildRouteRequestKey(
        oLat: Double,
        oLng: Double,
        dLat: Double,
        dLng: Double,
        transitMode: String
    ): String {
        return String.format(
            Locale.US,
            "%.5f,%.5f->%.5f,%.5f|%s",
            oLat, oLng, dLat, dLng, transitMode.trim().lowercase(Locale.US)
        )
    }

    private fun applySelectedRoute(
        route: RoutePreview,
        selectedIndex: Int,
        allRoutes: List<RoutePreview>
    ) {
        val state = _uiState.value
        val eta = EtaCalculator.calculate(
            route = route,
            transitMode = state.selectedTransitMode,
            nowMs = clockMillis(),
            zoneId = zoneIdProvider()
        )
        _uiState.update { current ->
            current.copy(
                routePreview = route,
                routeAlternatives = allRoutes,
                selectedRouteIndex = selectedIndex,
                isLoadingRoutePreview = false,
                routePreviewError = null,
                routeUnavailableForMode = false,
                etaResult = eta,
                autoEtaSuggestedMinutes = if (current.isManualEtaOverride) {
                    eta?.durationMinutes?.toFloat()
                } else {
                    null
                },
                etaMinutes = if (!current.isManualEtaOverride && eta != null) {
                    eta.durationMinutes.toFloat().coerceIn(5f, 240f)
                } else {
                    current.etaMinutes
                }
            )
        }
    }

    fun fetchRoutePreview(force: Boolean = false) {
        val state = _uiState.value
        val oLat = state.originLat
        val oLng = state.originLng
        val dest = state.selectedDestination
        if (oLat == null || oLng == null || dest == null || !dest.hasValidCoordinates()) {
            return
        }

        if (EtaCalculator.osrmProfileForMode(state.selectedTransitMode) == null) {
            routePreviewJob?.cancel()
            activeRouteRequestId++
            inFlightRouteKey = null
            lastResolvedRouteKey = null
            _uiState.update {
                it.copy(
                    routePreview = null,
                    routeAlternatives = emptyList(),
                    selectedRouteIndex = 0,
                    etaResult = null,
                    autoEtaSuggestedMinutes = null,
                    isLoadingRoutePreview = false,
                    routeUnavailableForMode = true,
                    routePreviewError = "Live rail ETA is unavailable without a transit timetable provider. Straight-line corridor distance is shown; set your expected arrival time manually."
                )
            }
            return
        }

        val requestKey = buildRouteRequestKey(oLat, oLng, dest.latitude, dest.longitude, state.selectedTransitMode)
        if (!force && (requestKey == inFlightRouteKey || (requestKey == lastResolvedRouteKey && state.routePreview != null))) {
            // Avoid duplicate network requests for the exact same route parameters.
            return
        }

        routePreviewJob?.cancel()
        val requestId = ++activeRouteRequestId
        inFlightRouteKey = requestKey

        routePreviewJob = viewModelScope.launch {
            // Immediately invalidate stale route distance, geometry, and ETA while new route loads.
            _uiState.update {
                it.copy(
                    routePreview = null,
                    routeAlternatives = emptyList(),
                    selectedRouteIndex = 0,
                    etaResult = null,
                    autoEtaSuggestedMinutes = null,
                    isLoadingRoutePreview = true,
                    routePreviewError = null,
                    routeUnavailableForMode = false
                )
            }
            val result = locationDataSource.fetchRouteAlternatives(
                originLat = oLat,
                originLng = oLng,
                destLat = dest.latitude,
                destLng = dest.longitude,
                transitMode = state.selectedTransitMode
            )
            // Drop stale responses if destination, pickup, or mode changed while in flight.
            if (requestId != activeRouteRequestId) return@launch
            inFlightRouteKey = null

            result.onSuccess { routes ->
                val primary = routes.firstOrNull()
                if (primary == null) {
                    lastResolvedRouteKey = null
                    _uiState.update {
                        it.copy(
                            routePreview = null,
                            routeAlternatives = emptyList(),
                            selectedRouteIndex = 0,
                            etaResult = null,
                            autoEtaSuggestedMinutes = null,
                            isLoadingRoutePreview = false,
                            routePreviewError = "No route returned for these coordinates. Tap Retry or choose another drop location."
                        )
                    }
                    return@onSuccess
                }
                lastResolvedRouteKey = requestKey
                applySelectedRoute(primary, 0, routes)
            }.onFailure { err ->
                lastResolvedRouteKey = null
                _uiState.update {
                    it.copy(
                        routePreview = null,
                        routeAlternatives = emptyList(),
                        selectedRouteIndex = 0,
                        etaResult = null,
                        autoEtaSuggestedMinutes = null,
                        isLoadingRoutePreview = false,
                        routePreviewError = err.localizedMessage
                            ?: "Unable to load route and calculate ETA. Tap Retry."
                    )
                }
            }
        }
    }

    fun retryRoutePreview() {
        fetchRoutePreview(force = true)
    }

    fun validateForSubmit(): String? {
        val state = _uiState.value
        val dest = state.selectedDestination
            ?: return "Please select a destination using the OpenStreetMap location search."
        if (!dest.hasValidCoordinates()) {
            return "Selected destination is missing valid coordinates. Please pick another place."
        }
        if (dest.toBackendName().length < 2) {
            return "Selected destination name is too short. Please choose a valid location."
        }
        return null
    }

    companion object {
        const val MAP_SETTLE_DELAY_MS = 900L
        const val SUBMIT_DEBOUNCE_MS = 500L
        const val TYPING_DEBOUNCE_MS = 650L
        // Minimum origin shift (50m) before triggering an automatic route & ETA refresh.
        const val ORIGIN_REFRESH_THRESHOLD_KM = 0.05
        // Authoritative safety corridor deviation threshold (NOT route distance).
        const val ROUTE_DEVIATION_THRESHOLD_METERS = 300

        fun provideFactory(locationDataSource: DestinationLocationDataSource): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return JourneySetupViewModel(locationDataSource) as T
                }
            }
    }
}
