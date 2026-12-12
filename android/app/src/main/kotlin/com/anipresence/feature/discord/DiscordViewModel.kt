package com.anipresence.feature.discord

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anipresence.core.NativeResult
import com.anipresence.core.PresenceInfo
import com.anipresence.core.RustCore
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.MediaKind
import com.anipresence.playback.PlaybackRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscordUiState(
    val presenceEnabled: Boolean = false,
    val musicEnabled: Boolean = false,
    val detected: DetectedMedia? = null,
    val preview: PresenceInfo? = null,
    val previewFailed: Boolean = false,
    val previewDisabled: Boolean = false,
)

/**
 * Produces a live preview of the presence AniPresence would publish.
 *
 * Toggles are persisted and consumed by the presence pipeline; the preview is
 * computed by the Rust core so it matches exactly what would be sent.
 */
class DiscordViewModel(
    private val preferences: UserPreferencesRepository,
    private val core: RustCore,
    playbackRepository: PlaybackRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DiscordUiState())
    val uiState: StateFlow<DiscordUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferences.discordPresenceEnabled.collect { enabled ->
                _uiState.update { it.copy(presenceEnabled = enabled) }
                updatePreview(lastDetected)
            }
        }
        viewModelScope.launch {
            preferences.musicPresenceEnabled.collect { enabled ->
                _uiState.update { it.copy(musicEnabled = enabled) }
                updatePreview(lastDetected)
            }
        }
        viewModelScope.launch {
            playbackRepository.current.collect { media -> updatePreview(media) }
        }
    }

    private var lastDetected: DetectedMedia? = null

    fun onPresenceEnabledChange(enabled: Boolean) {
        viewModelScope.launch { preferences.setDiscordPresenceEnabled(enabled) }
    }

    fun onMusicEnabledChange(enabled: Boolean) {
        viewModelScope.launch { preferences.setMusicPresenceEnabled(enabled) }
    }

    private suspend fun updatePreview(media: DetectedMedia?) {
        lastDetected = media
        if (media == null) {
            _uiState.update {
                it.copy(detected = null, preview = null, previewFailed = false, previewDisabled = false)
            }
            return
        }
        val enabled = if (media.kind == MediaKind.Music) {
            _uiState.value.musicEnabled
        } else {
            _uiState.value.presenceEnabled
        }
        if (!enabled) {
            _uiState.update {
                it.copy(
                    detected = media,
                    preview = null,
                    previewFailed = false,
                    previewDisabled = true,
                )
            }
            return
        }
        val result = if (media.kind == MediaKind.Music) {
            core.musicPresence(
                track = media.title,
                artist = media.artist,
                paused = !media.isPlaying,
            )
        } else {
            core.animePresence(
                title = media.title,
                episode = media.episode,
                paused = !media.isPlaying,
            )
        }
        _uiState.update { state ->
            when (result) {
                is NativeResult.Success -> state.copy(
                    detected = media,
                    preview = result.value,
                    previewFailed = false,
                    previewDisabled = false,
                )

                else -> state.copy(
                    detected = media,
                    preview = null,
                    previewFailed = true,
                    previewDisabled = false,
                )
            }
        }
    }

    companion object {
        fun factory(
            preferences: UserPreferencesRepository,
            core: RustCore,
            playbackRepository: PlaybackRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(DiscordViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                @Suppress("UNCHECKED_CAST")
                return DiscordViewModel(preferences, core, playbackRepository) as T
            }
        }
    }
}
