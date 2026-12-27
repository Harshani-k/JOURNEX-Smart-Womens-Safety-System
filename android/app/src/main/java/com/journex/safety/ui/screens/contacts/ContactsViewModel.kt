package com.journex.safety.ui.screens.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.local.entity.ContactEntity
import com.journex.safety.data.remote.model.ContactInviteCodeDto
import com.journex.safety.data.repository.JournexRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContactsUiState(
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val activeInviteDialog: ContactInviteCodeDto? = null
)

class ContactsViewModel(
    private val repository: JournexRepository
) : ViewModel() {

    val contacts: StateFlow<List<ContactEntity>> = repository.trustedContactsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        refreshContacts()
    }

    fun refreshContacts() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.syncContactsFromServer()
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Failed to load trusted contacts."
                        )
                    }
                }
        }
    }

    fun addContact(
        name: String,
        relationship: String,
        phone: String,
        isPrimary: Boolean = false,
        priority: Int = 1
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null, statusMessage = null) }
            repository.addContact(name, relationship, phone, isPrimary, priority)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Trusted contact saved and synced."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to add trusted contact."
                        )
                    }
                }
        }
    }

    fun deleteContact(contact: ContactEntity) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null, statusMessage = null) }
            repository.deleteContact(contact)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Contact removed."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to delete contact."
                        )
                    }
                }
        }
    }

    fun setPrimaryContact(contact: ContactEntity) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            repository.setPrimaryContact(contact)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "${contact.name} set as primary emergency guardian."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to update primary contact."
                        )
                    }
                }
        }
    }

    fun openParentInviteCode(contact: ContactEntity) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            repository.getOrCreateInviteCode(contact)
                .onSuccess { dto ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            activeInviteDialog = dto
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to retrieve parent invitation code."
                        )
                    }
                }
        }
    }

    fun dismissInviteDialog() {
        _uiState.update { it.copy(activeInviteDialog = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    companion object {
        fun provideFactory(repository: JournexRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ContactsViewModel(repository) as T
                }
            }
    }
}
