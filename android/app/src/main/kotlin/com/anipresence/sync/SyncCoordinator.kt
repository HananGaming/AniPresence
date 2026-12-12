package com.anipresence.sync

import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.account.AuthRepository
import com.anipresence.data.account.Provider
import com.anipresence.data.anime.TrackingRepository
import com.anipresence.data.net.ApiResult
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.MediaKind
import com.anipresence.playback.PlaybackRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Observable state of the sync engine. */
sealed interface SyncState {
    data object Idle : SyncState

    data object Running : SyncState

    data class Finished(
        val synced: Int,
        val remaining: Int,
        val needsAuth: Boolean,
    ) : SyncState
}

/**
 * Turns detections into provider progress updates.
 *
 * Detected titles are matched against provider catalogs (Rust scorer), queued
 * durably, then pushed using the Rust sync decision so duplicates and
 * regressions never reach the API. Failures are classified: auth problems stop
 * the provider until reconnection, network/rate-limit failures are retried on
 * the next detection or manual sync.
 */
class SyncCoordinator(
    private val queue: PendingUpdateStore,
    private val tracking: TrackingRepository,
    private val auth: AuthRepository,
    private val preferences: UserPreferencesRepository,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    val pending: StateFlow<List<PendingUpdate>> = queue.pending.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    private val mutex = Mutex()
    private var lastDetectionKey: String? = null

    /** Starts consuming detections. Call once from the application container. */
    fun observePlayback(playback: PlaybackRepository) {
        scope.launch {
            playback.current.collect { media ->
                if (media == null || !media.isPlaying || media.kind != MediaKind.Video) {
                    return@collect
                }
                if (!preferences.autoSyncEnabled.first()) return@collect
                handleDetected(media)
            }
        }
    }

    fun syncNow() {
        scope.launch { processQueue() }
    }

    suspend fun enqueue(
        provider: Provider,
        animeId: Long,
        animeTitle: String,
        episode: Int,
        status: String? = null,
    ) {
        queue.upsert(
            PendingUpdate(
                provider = provider.id,
                animeId = animeId,
                animeTitle = animeTitle,
                episode = episode,
                status = status,
                createdAtMs = clock(),
            ),
        )
    }

    private suspend fun handleDetected(media: DetectedMedia) {
        val episode = media.episode ?: return
        val key = "${media.packageName}|${media.title}|$episode"
        if (key == lastDetectionKey) return
        lastDetectionKey = key

        for (provider in Provider.entries) {
            if (!auth.isConnected(provider)) continue
            val candidates = when (val found = tracking.search(provider, media.title)) {
                is ApiResult.Success -> found.value
                else -> continue
            }
            val match = tracking.bestMatch(media.title, candidates) ?: continue
            enqueue(provider, match.id, match.title, episode)
        }
        processQueue()
    }

    suspend fun processQueue() {
        mutex.withLock {
            val snapshot = queue.pending.first()
            if (snapshot.isEmpty()) {
                _state.value = SyncState.Finished(synced = 0, remaining = 0, needsAuth = false)
                return
            }
            _state.value = SyncState.Running
            var synced = 0
            var needsAuth = false
            val autoComplete = preferences.autoCompleteEnabled.first()

            for (item in snapshot) {
                val provider = Provider.fromId(item.provider)
                if (provider == null) {
                    queue.remove(item.provider, item.animeId)
                    continue
                }
                if (!auth.isConnected(provider)) {
                    needsAuth = true
                    continue
                }

                val entryResult = tracking.listEntry(provider, item.animeId)
                if (entryResult is ApiResult.Success) {
                    val entry = entryResult.value
                    if (entry == null) {
                        // Not on the list yet: push directly, creating the entry.
                        val result = tracking.updateProgress(
                            provider = provider,
                            animeId = item.animeId,
                            progress = item.episode,
                            status = item.status ?: "watching",
                        )
                        val outcome = handlePushResult(item, result)
                        if (outcome.synced) synced++
                        if (outcome.needsAuth) needsAuth = true
                    } else {
                        val result = tracking.syncDetectedEpisode(
                            provider = provider,
                            entry = entry,
                            detectedEpisode = item.episode,
                            autoComplete = autoComplete,
                        )
                        when (result) {
                            is ApiResult.Success -> {
                                synced++
                                queue.remove(item.provider, item.animeId)
                            }

                            ApiResult.Unauthorized -> {
                                needsAuth = true
                                queue.markAttempt(item.provider, item.animeId, "auth")
                            }

                            ApiResult.RateLimited -> {
                                queue.markAttempt(item.provider, item.animeId, "rate-limit")
                            }

                            ApiResult.NetworkError -> {
                                queue.markAttempt(item.provider, item.animeId, "network")
                            }

                            is ApiResult.Failure -> {
                                val attempts = item.attempts + 1
                                if (attempts >= MAX_ATTEMPTS) {
                                    queue.remove(item.provider, item.animeId)
                                } else {
                                    queue.markAttempt(item.provider, item.animeId, "error")
                                }
                            }
                        }
                    }
                } else {
                    when (entryResult) {
                        ApiResult.Unauthorized -> {
                            needsAuth = true
                            queue.markAttempt(item.provider, item.animeId, "auth")
                        }

                        ApiResult.RateLimited -> {
                            queue.markAttempt(item.provider, item.animeId, "rate-limit")
                        }

                        ApiResult.NetworkError -> {
                            queue.markAttempt(item.provider, item.animeId, "network")
                        }

                        else -> {
                            if (item.attempts + 1 >= MAX_ATTEMPTS) {
                                queue.remove(item.provider, item.animeId)
                            } else {
                                queue.markAttempt(item.provider, item.animeId, "error")
                            }
                        }
                    }
                }
            }

            val remaining = queue.pending.first().size
            _state.value = SyncState.Finished(synced, remaining, needsAuth)
        }
    }

    private data class PushOutcome(val synced: Boolean, val needsAuth: Boolean)

    private suspend fun handlePushResult(
        item: PendingUpdate,
        result: ApiResult<Unit>,
    ): PushOutcome = when (result) {
        is ApiResult.Success -> {
            queue.remove(item.provider, item.animeId)
            PushOutcome(synced = true, needsAuth = false)
        }

        ApiResult.Unauthorized -> {
            queue.markAttempt(item.provider, item.animeId, "auth")
            PushOutcome(synced = false, needsAuth = true)
        }

        ApiResult.RateLimited -> {
            queue.markAttempt(item.provider, item.animeId, "rate-limit")
            PushOutcome(synced = false, needsAuth = false)
        }

        ApiResult.NetworkError -> {
            queue.markAttempt(item.provider, item.animeId, "network")
            PushOutcome(synced = false, needsAuth = false)
        }

        is ApiResult.Failure -> {
            if (item.attempts + 1 >= MAX_ATTEMPTS) {
                queue.remove(item.provider, item.animeId)
            } else {
                queue.markAttempt(item.provider, item.animeId, "error")
            }
            PushOutcome(synced = false, needsAuth = false)
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
