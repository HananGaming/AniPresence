package com.anipresence.playback

import com.anipresence.core.NativeResult
import com.anipresence.core.RustCore
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.correction.CorrectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Single source of truth for current playback detection.
 *
 * Raw media metadata is parsed by the Rust core off the main thread; only
 * meaningful changes (title, episode, playing state) are published, so noisy
 * position updates never reach the UI or trigger network work.
 */
class PlaybackRepository(
    private val core: RustCore,
    private val scope: CoroutineScope,
    private val corrections: CorrectionStore,
    preferences: UserPreferencesRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _current = MutableStateFlow<DetectedMedia?>(null)
    val current: StateFlow<DetectedMedia?> = _current.asStateFlow()

    @Volatile
    private var detectionEnabled = true

    init {
        scope.launch {
            preferences.detectionEnabled.collect { enabled ->
                detectionEnabled = enabled
                if (!enabled) _current.value = null
            }
        }
    }

    /** Metadata observed for a session, before Rust parsing. */
    data class RawMedia(
        val packageName: String,
        val appLabel: String,
        val title: String,
        val artist: String? = null,
        val album: String? = null,
        val isPlaying: Boolean,
        val positionMs: Long? = null,
        val durationMs: Long? = null,
        val kind: MediaKind = MediaKind.Video,
        val source: PlaybackSource = PlaybackSource.MediaSession,
    )

    fun onMedia(raw: RawMedia) {
        if (!detectionEnabled) return
        // Ignore ads, trailers and notification blips.
        if (raw.durationMs != null && raw.durationMs in 1..MIN_DURATION_MS) return
        scope.launch {
            val parsed = when (
                val result = core.parseMedia(
                    title = raw.title,
                    artist = raw.artist.orEmpty(),
                    album = raw.album.orEmpty(),
                )
            ) {
                is NativeResult.Success -> result.value
                else -> null
            }
            val correction = corrections.find(raw.packageName, raw.title)
            val cleanedTitle = correction?.correctedTitle?.takeIf { it.isNotBlank() }
                ?: parsed?.title?.takeIf { it.isNotBlank() }
                ?: raw.title
            val next = DetectedMedia(
                packageName = raw.packageName,
                appLabel = raw.appLabel,
                title = if (raw.kind == MediaKind.Music) raw.title else cleanedTitle,
                rawTitle = raw.title,
                artist = raw.artist,
                album = raw.album,
                episode = if (raw.kind == MediaKind.Music) {
                    null
                } else {
                    correction?.episode ?: parsed?.episode
                },
                season = if (raw.kind == MediaKind.Music) null else parsed?.season,
                isPlaying = raw.isPlaying,
                positionMs = raw.positionMs,
                durationMs = raw.durationMs,
                kind = raw.kind,
                source = raw.source,
                capturedAtMs = clock(),
            )
            if (isMeaningfulChange(_current.value, next)) {
                _current.value = next
            }
        }
    }

    /** The app stopped or its session disappeared. */
    fun onMediaStopped(packageName: String) {
        val current = _current.value ?: return
        if (current.packageName == packageName) {
            _current.value = null
        }
    }

    fun clear() {
        _current.value = null
    }

    private fun isMeaningfulChange(previous: DetectedMedia?, next: DetectedMedia): Boolean {
        if (previous == null) return true
        return previous.packageName != next.packageName ||
            previous.title != next.title ||
            previous.episode != next.episode ||
            previous.season != next.season ||
            previous.isPlaying != next.isPlaying ||
            previous.artist != next.artist
    }

    private companion object {
        /** Shorter media (ads, sound effects) is ignored. */
        const val MIN_DURATION_MS = 30_000L
    }
}
