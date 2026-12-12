package com.anipresence.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.core.NativeNormalizationResult
import com.anipresence.core.RustTitleNormalizer
import com.anipresence.data.UserPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface NormalizationUiState {
    data object Idle : NormalizationUiState

    data object Loading : NormalizationUiState

    data class Success(val title: String) : NormalizationUiState

    data object Unavailable : NormalizationUiState

    data object Error : NormalizationUiState
}

data class HomeUiState(
    val titleInput: String = "  Spy   x Family ",
    val nativeLibraryAvailable: Boolean = false,
    val showNormalizationPanel: Boolean = true,
    val normalization: NormalizationUiState = NormalizationUiState.Idle,
)

class HomeViewModel(
    private val titleNormalizer: RustTitleNormalizer,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        HomeUiState(nativeLibraryAvailable = titleNormalizer.isAvailable),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.showNormalizationPanel.collect { showPanel ->
                _uiState.update { state ->
                    state.copy(showNormalizationPanel = showPanel)
                }
            }
        }
    }

    fun onTitleInputChange(input: String) {
        _uiState.update { state ->
            state.copy(
                titleInput = input,
                normalization = NormalizationUiState.Idle,
            )
        }
    }

    fun normalizeTitle() {
        if (_uiState.value.normalization is NormalizationUiState.Loading) return

        val input = _uiState.value.titleInput
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(normalization = NormalizationUiState.Loading)
            }

            val result = when (val nativeResult = titleNormalizer.normalizeTitle(input)) {
                is NativeNormalizationResult.Success -> {
                    NormalizationUiState.Success(nativeResult.title)
                }

                NativeNormalizationResult.Unavailable -> NormalizationUiState.Unavailable
                NativeNormalizationResult.Error -> NormalizationUiState.Error
            }
            _uiState.update { state -> state.copy(normalization = result) }
        }
    }

    companion object {
        fun factory(
            titleNormalizer: RustTitleNormalizer,
            preferencesRepository: UserPreferencesRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return HomeViewModel(titleNormalizer, preferencesRepository) as T
            }
        }
    }
}
