package com.journex.safety.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.local.entity.SafetyProfileEntity
import com.journex.safety.data.repository.JournexRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ProfileSyncStatus(val label: String) {
    LOCAL("Local"),
    SYNCING("Syncing"),
    SYNCED("Synced"),
    SYNC_FAILED("Sync Failed")
}

data class ProfileUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val syncStatus: ProfileSyncStatus = ProfileSyncStatus.LOCAL,
    val accountFullName: String = "",
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

class ProfileViewModel(
    private val repository: JournexRepository
) : ViewModel() {

    val profile: StateFlow<SafetyProfileEntity?> = repository.safetyProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        refreshProfile()
    }

    fun refreshProfile() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    syncStatus = ProfileSyncStatus.SYNCING,
                    errorMessage = null
                )
            }
            val accountName = repository.fetchAccountFullNameFromServer().orEmpty()
            val result = repository.syncProfileFromServer()
            result.onSuccess { entity ->
                val resolvedSync = when (entity?.syncStatus) {
                    "SYNCED" -> ProfileSyncStatus.SYNCED
                    "SYNC_FAILED" -> ProfileSyncStatus.SYNC_FAILED
                    else -> ProfileSyncStatus.LOCAL
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        syncStatus = resolvedSync,
                        accountFullName = accountName
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        syncStatus = ProfileSyncStatus.SYNC_FAILED,
                        accountFullName = accountName,
                        errorMessage = err.localizedMessage ?: "Unable to sync profile from server."
                    )
                }
            }
        }
    }

    fun saveProfile(
        fullName: String,
        bloodGroup: String,
        allergies: String,
        homeAddress: String,
        emergencyNotes: String,
        emergencyMessage: String = "",
        preferredLanguage: String = "en"
    ) {
        if (fullName.trim().length < 2) {
            _uiState.update { it.copy(errorMessage = "Full name must be at least 2 characters.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    syncStatus = ProfileSyncStatus.SYNCING,
                    errorMessage = null,
                    statusMessage = null
                )
            }
            val result = repository.saveSafetyProfile(
                SafetyProfileEntity(
                    id = 1,
                    fullName = fullName.trim(),
                    bloodGroup = bloodGroup.trim(),
                    allergies = allergies.trim(),
                    homeAddress = homeAddress.trim(),
                    emergencyNotes = emergencyNotes.trim(),
                    preferredLanguage = preferredLanguage.ifBlank { "en" },
                    emergencyMessage = emergencyMessage.trim()
                )
            )
            result.onSuccess { synced ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        syncStatus = ProfileSyncStatus.SYNCED,
                        accountFullName = synced.fullName,
                        statusMessage = "Safety profile saved and synced to server."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        syncStatus = ProfileSyncStatus.SYNC_FAILED,
                        errorMessage = err.localizedMessage ?: "Failed to sync safety profile."
                    )
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    companion object {
        fun provideFactory(repository: JournexRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ProfileViewModel(repository) as T
                }
            }
    }
}
