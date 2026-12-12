package com.anipresence.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.data.account.AccountRepository
import com.anipresence.data.account.Provider
import com.anipresence.data.anime.AnimeSummary
import com.anipresence.data.anime.ListEntry
import com.anipresence.data.anime.TrackingRepository
import com.anipresence.data.correction.CorrectionStore
import com.anipresence.data.correction.TitleCorrection
import com.anipresence.data.net.ApiResult
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.PlaybackRepository
import com.anipresence.sync.SyncCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** User-facing activity messages; the screen maps them to string resources. */
enum class ActivityMessage {
    SearchFailed,
    NoResults,
    NeedsAuth,
    RateLimited,
    NetworkError,
    EntryLoaded,
    ProgressQueued,
    CorrectionSaved,
    CorrectionRemoved,
    NativeUnavailable,
}

data class ActivityUiState(
    val detected: DetectedMedia? = null,
    val provider: Provider = Provider.AniList,
    val connectedProviders: Set<Provider> = emptySet(),
    val query: String = "",
    val searching: Boolean = false,
    val results: List<AnimeSummary> = emptyList(),
    val selected: AnimeSummary? = null,
    val entry: ListEntry? = null,
    val loadingEntry: Boolean = false,
    val titleInput: String = "",
    val episodeInput: String = "",
    val message: ActivityMessage? = null,
    val busy: Boolean = false,
)

class ActivityViewModel(
    private val playbackRepository: PlaybackRepository,
    private val correctionStore: CorrectionStore,
    private val trackingRepository: TrackingRepository,
    private val accountRepository: AccountRepository,
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ActivityUiState())
    val uiState: StateFlow<ActivityUiState> = _uiState.asStateFlow()

    private var lastRawTitle: String? = null

    init {
        viewModelScope.launch {
            playbackRepository.current.collect { media ->
                _uiState.update { state ->
                    val isNewMedia = media?.rawTitle != null && media.rawTitle != lastRawTitle
                    lastRawTitle = media?.rawTitle
                    state.copy(
                        detected = media,
                        titleInput = if (isNewMedia) media?.title.orEmpty() else state.titleInput,
                        episodeInput = if (isNewMedia) {
                            media?.episode?.toString().orEmpty()
                        } else {
                            state.episodeInput
                        },
                    )
                }
            }
        }
        viewModelScope.launch {
            accountRepository.states.collect { states ->
                _uiState.update { state ->
                    state.copy(
                        connectedProviders = states.values
                            .filter { it.connected }
                            .map { it.provider }
                            .toSet(),
                    )
                }
            }
        }
        viewModelScope.launch { accountRepository.refreshAll() }
    }

    fun onProviderChange(provider: Provider) {
        _uiState.update {
            it.copy(
                provider = provider,
                results = emptyList(),
                selected = null,
                entry = null,
                message = null,
            )
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun onTitleInputChange(value: String) {
        _uiState.update { it.copy(titleInput = value) }
    }

    fun onEpisodeInputChange(value: String) {
        _uiState.update { it.copy(episodeInput = value.filter(Char::isDigit)) }
    }

    fun search() {
        val state = _uiState.value
        if (state.searching || state.query.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(searching = true, message = null) }
            val result = trackingRepository.search(state.provider, state.query.trim())
            _uiState.update { current ->
                when (result) {
                    is ApiResult.Success -> current.copy(
                        searching = false,
                        results = result.value,
                        message = if (result.value.isEmpty()) ActivityMessage.NoResults else null,
                    )

                    ApiResult.Unauthorized -> current.copy(
                        searching = false,
                        message = ActivityMessage.NeedsAuth,
                    )

                    ApiResult.RateLimited -> current.copy(
                        searching = false,
                        message = ActivityMessage.RateLimited,
                    )

                    ApiResult.NetworkError -> current.copy(
                        searching = false,
                        message = ActivityMessage.NetworkError,
                    )

                    is ApiResult.Failure -> current.copy(
                        searching = false,
                        message = ActivityMessage.SearchFailed,
                    )
                }
            }
        }
    }

    fun select(anime: AnimeSummary) {
        _uiState.update { it.copy(selected = anime, entry = null, loadingEntry = true) }
        viewModelScope.launch {
            val result = trackingRepository.listEntry(anime.provider, anime.id)
            _uiState.update { state ->
                when (result) {
                    is ApiResult.Success -> state.copy(
                        loadingEntry = false,
                        entry = result.value,
                        message = ActivityMessage.EntryLoaded,
                    )

                    ApiResult.Unauthorized -> state.copy(
                        loadingEntry = false,
                        message = ActivityMessage.NeedsAuth,
                    )

                    ApiResult.RateLimited -> state.copy(
                        loadingEntry = false,
                        message = ActivityMessage.RateLimited,
                    )

                    ApiResult.NetworkError -> state.copy(
                        loadingEntry = false,
                        message = ActivityMessage.NetworkError,
                    )

                    is ApiResult.Failure -> state.copy(
                        loadingEntry = false,
                        message = ActivityMessage.SearchFailed,
                    )
                }
            }
        }
    }

    fun saveCorrection() {
        val state = _uiState.value
        val detected = state.detected ?: return
        val title = state.titleInput.trim()
        if (title.isBlank()) return
        viewModelScope.launch {
            correctionStore.save(
                TitleCorrection(
                    packageName = detected.packageName,
                    rawTitle = detected.rawTitle,
                    correctedTitle = title,
                    episode = state.episodeInput.toIntOrNull(),
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
            _uiState.update { it.copy(message = ActivityMessage.CorrectionSaved) }
        }
    }

    fun removeCorrection() {
        val detected = _uiState.value.detected ?: return
        viewModelScope.launch {
            correctionStore.remove(detected.packageName, detected.rawTitle)
            _uiState.update { it.copy(message = ActivityMessage.CorrectionRemoved) }
        }
    }

    fun pushProgress() {
        val state = _uiState.value
        val selected = state.selected ?: return
        val episode = state.episodeInput.toIntOrNull() ?: return
        if (state.busy) return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, message = null) }
            syncCoordinator.enqueue(
                provider = selected.provider,
                animeId = selected.id,
                animeTitle = selected.title,
                episode = episode,
            )
            syncCoordinator.processQueue()
            _uiState.update { it.copy(busy = false, message = ActivityMessage.ProgressQueued) }
        }
    }

    companion object {
        fun factory(
            playbackRepository: PlaybackRepository,
            correctionStore: CorrectionStore,
            trackingRepository: TrackingRepository,
            accountRepository: AccountRepository,
            syncCoordinator: SyncCoordinator,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(ActivityViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return ActivityViewModel(
                    playbackRepository,
                    correctionStore,
                    trackingRepository,
                    accountRepository,
                    syncCoordinator,
                ) as T
            }
        }
    }
}
