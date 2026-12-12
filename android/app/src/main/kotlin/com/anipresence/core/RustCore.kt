package com.anipresence.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Outcome of a native call, without exposing JNI failures to the UI. */
sealed interface NativeResult<out T> {
    data class Success<T>(val value: T) : NativeResult<T>

    data object Unavailable : NativeResult<Nothing>

    data object Error : NativeResult<Nothing>
}

/**
 * Synchronous boundary to the Rust core. Implementations are called from a
 * worker dispatcher only; [RustCore] enforces that.
 */
interface NativeCoreBridge {
    val isAvailable: Boolean

    fun parseMedia(title: String, artist: String, album: String): String?

    fun matchTitle(query: String, candidates: String): String?

    fun decideProgress(
        progress: Int,
        total: Int,
        status: String,
        detected: Int,
        autoComplete: Boolean,
    ): String?

    fun animePresence(
        title: String,
        episode: Int,
        total: Int,
        paused: Boolean,
        startedAt: Long,
    ): String?

    fun musicPresence(
        track: String,
        artist: String,
        paused: Boolean,
        startedAt: Long,
    ): String?
}

/**
 * Main-safe wrapper around the Rust core.
 *
 * Every call is dispatched to [dispatcher] and mapped to a [NativeResult];
 * missing libraries, missing symbols and native failures never crash the UI.
 */
class RustCore(
    private val bridge: NativeCoreBridge = AniPresenceNative,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val isAvailable: Boolean
        get() = bridge.isAvailable

    suspend fun parseMedia(
        title: String,
        artist: String = "",
        album: String = "",
    ): NativeResult<ParsedMedia> = call {
        NativeWire.parseMedia(
            bridge.parseMedia(title, artist, album) ?: return@call null,
        )
    }

    suspend fun matchTitle(query: String, candidates: List<String>): NativeResult<TitleMatch?> = call {
        val encodedCandidates = candidates
            .map { it.replace('\n', ' ').replace('\u001F', ' ') }
            .joinToString("\n")
        NativeWire.parseMatch(bridge.matchTitle(query, encodedCandidates) ?: return@call null)
    }

    suspend fun decideProgress(
        progress: Int,
        total: Int,
        status: String,
        detected: Int,
        autoComplete: Boolean,
    ): NativeResult<ProgressDecision> = call {
        NativeWire.parseDecision(
            bridge.decideProgress(progress, total, status, detected, autoComplete)
                ?: return@call null,
        )
    }

    suspend fun animePresence(
        title: String,
        episode: Int? = null,
        total: Int? = null,
        paused: Boolean = false,
        startedAt: Long? = null,
    ): NativeResult<PresenceInfo> = call {
        NativeWire.parsePresence(
            bridge.animePresence(
                title = title,
                episode = episode ?: -1,
                total = total ?: -1,
                paused = paused,
                startedAt = startedAt ?: -1L,
            ) ?: return@call null,
        )
    }

    suspend fun musicPresence(
        track: String,
        artist: String? = null,
        paused: Boolean = false,
        startedAt: Long? = null,
    ): NativeResult<PresenceInfo> = call {
        NativeWire.parsePresence(
            bridge.musicPresence(
                track = track,
                artist = artist.orEmpty(),
                paused = paused,
                startedAt = startedAt ?: -1L,
            ) ?: return@call null,
        )
    }

    private suspend fun <T> call(block: () -> T?): NativeResult<T> = withContext(dispatcher) {
        if (!bridge.isAvailable) {
            return@withContext NativeResult.Unavailable
        }
        try {
            block()?.let { NativeResult.Success(it) } ?: NativeResult.Unavailable
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            NativeResult.Error
        } catch (_: LinkageError) {
            NativeResult.Error
        }
    }
}
