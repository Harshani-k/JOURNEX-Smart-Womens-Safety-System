package com.journex.safety.ui.screens.parent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.remote.model.LinkedUserSummary
import com.journex.safety.data.remote.model.ParentDashboardData
import com.journex.safety.data.repository.AuthRepository
import com.journex.safety.data.repository.ParentRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ParentDashboardUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val data: ParentDashboardData? = null,
    val linkedUsers: List<LinkedUserSummary> = emptyList(),
    val selectedUserId: Int? = null,
    val errorMessage: String? = null,
    val showLinkDialog: Boolean = false,
    val isLinking: Boolean = false,
    val linkError: String? = null,
    val linkSuccessMessage: String? = null
)

class ParentDashboardViewModel(
    private val parentRepository: ParentRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ParentDashboardUiState(isLoading = true))
    val uiState: StateFlow<ParentDashboardUiState> = _uiState.asStateFlow()

    init {
        loadDashboard()
    }

    fun selectLinkedUser(userId: Int) {
        _uiState.update { it.copy(selectedUserId = userId) }
        loadDashboard(isRefresh = true, targetUserId = userId)
    }

    fun loadDashboard(isRefresh: Boolean = false, targetUserId: Int? = _uiState.value.selectedUserId) {
        viewModelScope.launch {
            _uiState.update {
                if (isRefresh) it.copy(isRefreshing = true, errorMessage = null)
                else it.copy(isLoading = true, errorMessage = null)
            }

            val linkedUsersRes = parentRepository.getLinkedUsers()
            val usersList = linkedUsersRes.getOrNull().orEmpty()

            val result = parentRepository.getParentDashboard(targetUserId)
            result.onSuccess { dashData ->
                val resolvedId = targetUserId
                    ?: dashData.sections?.linkedFamilyMember?.userId
                    ?: usersList.firstOrNull()?.userId
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        data = dashData,
                        linkedUsers = usersList,
                        selectedUserId = resolvedId,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        linkedUsers = usersList,
                        errorMessage = err.localizedMessage ?: "Failed to synchronize dashboard."
                    )
                }
            }
        }
    }

    fun linkUserByInviteCode(inviteCode: String) {
        if (inviteCode.isBlank()) {
            _uiState.update { it.copy(linkError = "Please enter an invitation code.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLinking = true, linkError = null) }
            val result = parentRepository.linkUser(inviteCode.trim())
            result.onSuccess { linkResponse ->
                _uiState.update {
                    it.copy(
                        isLinking = false,
                        showLinkDialog = false,
                        selectedUserId = linkResponse.userId,
                        linkSuccessMessage = "Successfully linked to ${linkResponse.userFullName}."
                    )
                }
                loadDashboard(isRefresh = true, targetUserId = linkResponse.userId)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLinking = false,
                        linkError = err.localizedMessage ?: "Failed to link. Check the code."
                    )
                }
            }
        }
    }

    fun setLinkDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showLinkDialog = visible, linkError = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, linkSuccessMessage = null) }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            authRepository.logout()
            onLoggedOut()
        }
    }

    companion object {
        fun provideFactory(
            parentRepository: ParentRepository,
            authRepository: AuthRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ParentDashboardViewModel(parentRepository, authRepository) as T
            }
        }
    }
}
