package com.journex.safety.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.repository.CheckInRepository
import com.journex.safety.data.repository.EmergencyRepository
import com.journex.safety.data.repository.JourneyRepository
import com.journex.safety.data.repository.JournexRepository
import com.journex.safety.data.repository.SafetyEventRepository
import com.journex.safety.data.security.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DashboardUiState(
    val userName: String = "Traveler",
    val isJourneyActive: Boolean = false,
    val activeJourneyId: Long? = null,
    val activeDestination: String? = null,
    val estimatedArrivalText: String? = null,
    val activeEtaMinutes: Int = 0,
    val journeyStartTimeMs: Long = 0L,
    val trustedContactsCount: Int = 0,
    val safePlacesNearbyCount: Int = 3,
    val journalEntriesCount: Int = 0,
    val currentRiskLevel: String = "LOW (NORMAL)",
    val isRealGpsActive: Boolean = false,
    val isLoading: Boolean = false,
    val snackbarMessage: String? = null
)

class DashboardViewModel(
    private val repository: JournexRepository? = null,
    private val emergencyRepository: EmergencyRepository? = null,
    private val sessionManager: SessionManager? = null,
    private val journeyRepository: JourneyRepository? = null,
    private val checkInRepository: CheckInRepository? = null,
    private val safetyEventRepository: SafetyEventRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    init {
        if (sessionManager != null && repository != null) {
            viewModelScope.launch {
                combine(sessionManager.sessionState, repository.safetyProfileFlow) { session, profile ->
                    session to profile
                }.collect { (session, profile) ->
                    val resolvedName = profile?.fullName?.trim()?.takeIf { it.isNotBlank() }
                        ?: session.fullName?.trim()?.takeIf { it.isNotBlank() }
                        ?: "Traveler"
                    _uiState.update { it.copy(userName = resolvedName) }
                }
            }
            viewModelScope.launch {
                sessionManager.sessionState.collect { session ->
                    if (session.isLoggedIn && session.role == "USER") {
                        syncDashboardData()
                    }
                }
            }
        } else if (sessionManager != null) {
            viewModelScope.launch {
                sessionManager.sessionState.collect { session ->
                    val display = session.fullName?.trim()?.takeIf { it.isNotBlank() } ?: "Traveler"
                    _uiState.update { it.copy(userName = display) }
                    if (session.isLoggedIn && session.role == "USER") {
                        syncDashboardData()
                    }
                }
            }
        } else if (repository != null) {
            viewModelScope.launch {
                repository.safetyProfileFlow.collect { profile ->
                    val display = profile?.fullName?.trim()?.takeIf { it.isNotBlank() } ?: "Traveler"
                    _uiState.update { it.copy(userName = display) }
                }
            }
        }
        repository?.let { repo ->
            viewModelScope.launch {
                repo.contactsCountFlow.collect { count ->
                    _uiState.update { it.copy(trustedContactsCount = count) }
                }
            }
            viewModelScope.launch {
                repo.decryptedIncidentLogsFlow.collect { logs ->
                    _uiState.update { it.copy(journalEntriesCount = logs.size) }
                }
            }
        }
        journeyRepository?.let { jr ->
            viewModelScope.launch {
                jr.activeJourneyFlow.collect { active ->
                    if (active != null && active.status == "ACTIVE") {
                        val etaMins = ((active.expectedArrivalTimeMs - System.currentTimeMillis()) / 60_000L)
                            .toInt().coerceAtLeast(1)
                        _uiState.update {
                            it.copy(
                                isJourneyActive = true,
                                activeJourneyId = active.serverJourneyId,
                                activeDestination = active.destinationName,
                                estimatedArrivalText = "${timeFmt.format(Date(active.expectedArrivalTimeMs))} (~$etaMins mins)",
                                activeEtaMinutes = etaMins,
                                journeyStartTimeMs = active.actualStartTimeMs ?: active.plannedStartTimeMs,
                                isRealGpsActive = true
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isJourneyActive = false,
                                activeJourneyId = null,
                                activeDestination = null,
                                estimatedArrivalText = null,
                                activeEtaMinutes = 0,
                                journeyStartTimeMs = 0L,
                                isRealGpsActive = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun syncDashboardData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            journeyRepository?.syncActiveJourney()
            repository?.syncContactsFromServer()
            repository?.syncProfileFromServer()
            emergencyRepository?.syncPendingEmergencies()
            checkInRepository?.syncPendingCheckIns()
            safetyEventRepository?.syncPendingEvents()
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    suspend fun createAndStartRealJourney(
        journeyTitle: String,
        startName: String,
        startAddress: String,
        startLatitude: Double?,
        startLongitude: Double?,
        destinationName: String,
        destinationAddress: String,
        destinationLatitude: Double?,
        destinationLongitude: Double?,
        etaMinutes: Int
    ): Result<Long> {
        val jr = journeyRepository
            ?: return Result.failure(Exception("Journey repository unavailable."))
        val result = jr.createAndStartJourney(
            journeyTitle = journeyTitle,
            startLocationName = startName,
            startLocationAddress = startAddress,
            startLatitude = startLatitude,
            startLongitude = startLongitude,
            destinationName = destinationName,
            destinationAddress = destinationAddress,
            destinationLatitude = destinationLatitude,
            destinationLongitude = destinationLongitude,
            etaMinutes = etaMinutes
        )
        return result.map { entity ->
            _uiState.update {
                it.copy(
                    snackbarMessage = "Journey monitoring started to ${entity.destinationName}."
                )
            }
            entity.serverJourneyId
        }
    }

    suspend fun completeBackendJourney(journeyId: Long, incognitoMode: Boolean = false): Result<Unit> {
        val jr = journeyRepository
            ?: return Result.failure(Exception("Journey repository unavailable."))
        val res = jr.completeActiveJourney(journeyId, incognitoMode)
        return res.map {
            _uiState.update {
                it.copy(
                    isJourneyActive = false,
                    activeJourneyId = null,
                    activeDestination = null,
                    estimatedArrivalText = null,
                    activeEtaMinutes = 0,
                    journeyStartTimeMs = 0L,
                    isRealGpsActive = false,
                    snackbarMessage = "Journey completed safely and recorded."
                )
            }
        }
    }

    suspend fun cancelBackendJourney(journeyId: Long, reason: String = "Cancelled by traveler"): Result<Unit> {
        val jr = journeyRepository
            ?: return Result.failure(Exception("Journey repository unavailable."))
        val res = jr.cancelActiveJourney(journeyId, reason)
        return res.map {
            _uiState.update {
                it.copy(
                    isJourneyActive = false,
                    activeJourneyId = null,
                    activeDestination = null,
                    estimatedArrivalText = null,
                    activeEtaMinutes = 0,
                    journeyStartTimeMs = 0L,
                    isRealGpsActive = false,
                    snackbarMessage = "Journey cancelled."
                )
            }
        }
    }

    fun triggerEmergencySos(
        journeyId: Long? = _uiState.value.activeJourneyId,
        latitude: Double? = null,
        longitude: Double? = null,
        onComplete: ((String?) -> Unit)? = null
    ) {
        val repo = emergencyRepository
        if (repo == null) {
            _uiState.update {
                it.copy(snackbarMessage = "Emergency service unavailable. No alert was sent — call emergency services directly.")
            }
            onComplete?.invoke(null)
            return
        }

        viewModelScope.launch {
            val result = repo.triggerEmergencySos(
                journeyId = journeyId,
                triggerType = "MANUAL_SOS",
                latitude = latitude,
                longitude = longitude
            )
            result.onSuccess { entity ->
                val msg = if (entity.syncStatus == "SYNCED") {
                    "EMERGENCY SOS RECORDED on server. Check delivery status for each contact."
                } else {
                    "OFFLINE — SOS NOT YET DELIVERED. Queued locally and will retry when internet returns."
                }
                _uiState.update { it.copy(snackbarMessage = msg) }
                onComplete?.invoke(repo.lastLiveTrackingUrl)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(snackbarMessage = err.localizedMessage ?: "SOS alert was not delivered. Call emergency services directly.")
                }
                onComplete?.invoke(null)
            }
        }
    }

    fun clearSnackbarMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun startJourney(destination: String, etaMinutes: Int, isRealGps: Boolean) {
        _uiState.update {
            it.copy(
                isJourneyActive = true,
                activeDestination = destination,
                estimatedArrivalText = "In $etaMinutes mins",
                activeEtaMinutes = etaMinutes,
                journeyStartTimeMs = System.currentTimeMillis(),
                isRealGpsActive = isRealGps,
                snackbarMessage = "Journey monitoring started to $destination."
            )
        }
    }

    fun endJourney() {
        val currentState = _uiState.value
        val activeId = currentState.activeJourneyId
        if (activeId != null && journeyRepository != null) {
            viewModelScope.launch {
                completeBackendJourney(activeId)
            }
            return
        }

        val destination = currentState.activeDestination ?: "Destination"
        val duration = currentState.activeEtaMinutes
        viewModelScope.launch {
            repository?.recordCompletedJourney(
                destination = destination,
                durationMinutes = if (duration > 0) duration else 20,
                distanceKm = "Route logged",
                safetyStatus = "Completed Safely"
            )
        }

        _uiState.update {
            it.copy(
                isJourneyActive = false,
                activeJourneyId = null,
                activeDestination = null,
                estimatedArrivalText = null,
                activeEtaMinutes = 0,
                journeyStartTimeMs = 0L,
                isRealGpsActive = false,
                snackbarMessage = "Journey completed safely and saved to history records."
            )
        }
    }

    companion object {
        fun provideFactory(
            repository: JournexRepository,
            emergencyRepository: EmergencyRepository? = null,
            sessionManager: SessionManager? = null,
            journeyRepository: JourneyRepository? = null,
            checkInRepository: CheckInRepository? = null,
            safetyEventRepository: SafetyEventRepository? = null
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DashboardViewModel(
                        repository = repository,
                        emergencyRepository = emergencyRepository,
                        sessionManager = sessionManager,
                        journeyRepository = journeyRepository,
                        checkInRepository = checkInRepository,
                        safetyEventRepository = safetyEventRepository
                    ) as T
                }
            }
    }
}
