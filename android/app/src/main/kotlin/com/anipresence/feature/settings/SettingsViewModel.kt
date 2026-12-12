package com.anipresence.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.data.UserPreferencesRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val showNormalizationPanel: Boolean = true,
    val isLoaded: Boolean = false,
    val isSaving: Boolean = false,
    val saveFailed: Boolean = false,
)

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.showNormalizationPanel.collect { showPanel ->
                _uiState.update { state ->
                    state.copy(
                        showNormalizationPanel = showPanel,
                        isLoaded = true,
                    )
                }
            }
        }
    }

    fun onShowNormalizationPanelChange(show: Boolean) {
        if (_uiState.value.isSaving) return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(isSaving = true, saveFailed = false)
            }
            try {
                preferencesRepository.setShowNormalizationPanel(show)
            } catch (_: IOException) {
                _uiState.update { state -> state.copy(saveFailed = true) }
            } finally {
                _uiState.update { state -> state.copy(isSaving = false) }
            }
        }
    }

    companion object {
        fun factory(
            preferencesRepository: UserPreferencesRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return SettingsViewModel(preferencesRepository) as T
            }
        }
    }
}
