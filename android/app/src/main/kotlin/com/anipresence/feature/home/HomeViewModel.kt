package com.anipresence.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.core.NativeNormalizationResult
import com.anipresence.core.RustTitleNormalizer
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.account.AccountRepository
import com.anipresence.data.account.AccountState
import com.anipresence.data.account.Provider
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.PlaybackRepository
import com.anipresence.sync.SyncCoordinator
import com.anipresence.sync.SyncState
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
    val detected: DetectedMedia? = null,
    val accounts: Map<Provider, AccountState> = emptyMap(),
    val pendingSyncs: Int = 0,
    val syncState: SyncState = SyncState.Idle,
    val discordPresenceEnabled: Boolean = false,
    val musicPresenceEnabled: Boolean = false,
)

class HomeViewModel(
    private val titleNormalizer: RustTitleNormalizer,
    private val preferencesRepository: UserPreferencesRepository,
    playbackRepository: PlaybackRepository,
    accountRepository: AccountRepository,
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        HomeUiState(nativeLibraryAvailable = titleNormalizer.isAvailable),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.showNormalizationPanel.collect { showPanel ->
                _uiState.update { state -> state.copy(showNormalizationPanel = showPanel) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.discordPresenceEnabled.collect { enabled ->
                _uiState.update { state -> state.copy(discordPresenceEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.musicPresenceEnabled.collect { enabled ->
                _uiState.update { state -> state.copy(musicPresenceEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            playbackRepository.current.collect { media ->
                _uiState.update { state -> state.copy(detected = media) }
            }
        }
        viewModelScope.launch {
            accountRepository.states.collect { accounts ->
                _uiState.update { state -> state.copy(accounts = accounts) }
            }
        }
        viewModelScope.launch {
            syncCoordinator.pending.collect { pending ->
                _uiState.update { state -> state.copy(pendingSyncs = pending.size) }
            }
        }
        viewModelScope.launch {
            syncCoordinator.state.collect { syncState ->
                _uiState.update { state -> state.copy(syncState = syncState) }
            }
        }
        viewModelScope.launch { accountRepository.refreshAll() }
    }

    fun onTitleInputChange(input: String) {
        _uiState.update { state ->
            state.copy(titleInput = input, normalization = NormalizationUiState.Idle)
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

    fun syncNow() {
        syncCoordinator.syncNow()
    }

    companion object {
        fun factory(
            titleNormalizer: RustTitleNormalizer,
            preferencesRepository: UserPreferencesRepository,
            playbackRepository: PlaybackRepository,
            accountRepository: AccountRepository,
            syncCoordinator: SyncCoordinator,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return HomeViewModel(
                    titleNormalizer,
                    preferencesRepository,
                    playbackRepository,
                    accountRepository,
                    syncCoordinator,
                ) as T
            }
        }
    }
}
