package com.anipresence.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Synchronous native boundary kept separate from main-safe application APIs. */
interface NativeTitleBridge {
    val isAvailable: Boolean

    /** Must only be invoked on a worker thread. */
    fun normalizeTitle(input: String): String?
}

/** Result of a real native call, without exposing JNI exceptions to the UI. */
sealed interface NativeNormalizationResult {
    data class Success(val title: String) : NativeNormalizationResult

    data object Unavailable : NativeNormalizationResult

    data object Error : NativeNormalizationResult
}

/**
 * Main-safe wrapper around the Rust title normalizer.
 *
 * Every native invocation is dispatched to [dispatcher], defaulting to
 * [Dispatchers.Default]. Missing libraries, missing symbols, and native runtime
 * failures are mapped to explicit results rather than crashing the UI.
 */
class RustTitleNormalizer(
    private val bridge: NativeTitleBridge = AniPresenceNative,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val isAvailable: Boolean
        get() = bridge.isAvailable

    suspend fun normalizeTitle(input: String): NativeNormalizationResult =
        withContext(dispatcher) {
            if (!bridge.isAvailable) {
                return@withContext NativeNormalizationResult.Unavailable
            }

            try {
                bridge.normalizeTitle(input)?.let { normalizedTitle ->
                    NativeNormalizationResult.Success(normalizedTitle)
                } ?: NativeNormalizationResult.Unavailable
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                NativeNormalizationResult.Error
            } catch (_: LinkageError) {
                NativeNormalizationResult.Error
            }
        }
}
