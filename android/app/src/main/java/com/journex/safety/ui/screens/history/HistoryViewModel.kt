package com.journex.safety.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.journex.safety.data.local.entity.JourneyRecordEntity
import com.journex.safety.data.repository.JourneyRepository
import com.journex.safety.data.repository.JournexRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class HistoryViewModel(
    private val repository: JournexRepository,
    private val journeyRepository: JourneyRepository? = null
) : ViewModel() {

    val journeyRecords: StateFlow<List<JourneyRecordEntity>> = repository.journeyHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    init {
        refreshHistory()
    }

    fun refreshHistory() {
        val jr = journeyRepository ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            jr.syncHistoryFromServer()
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Unable to load history from server."
                        )
                    }
                }
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            repository.clearJourneyHistory()
        }
    }

    companion object {
        fun provideFactory(
            repository: JournexRepository,
            journeyRepository: JourneyRepository? = null
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HistoryViewModel(repository, journeyRepository) as T
                }
            }
    }
}
