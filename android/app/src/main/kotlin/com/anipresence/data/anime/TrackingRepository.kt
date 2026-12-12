package com.anipresence.data.anime

import com.anipresence.core.NativeResult
import com.anipresence.core.RustCore
import com.anipresence.data.account.AuthRepository
import com.anipresence.data.account.Provider
import com.anipresence.data.anilist.AniListClient
import com.anipresence.data.mal.MalClient
import com.anipresence.data.net.ApiResult

/**
 * Provider-agnostic tracking operations: search, list state and progress
 * updates. Resolves tokens through [AuthRepository] so refresh is centralized.
 */
class TrackingRepository(
    private val auth: AuthRepository,
    private val anilist: AniListClient,
    private val mal: MalClient,
    private val core: RustCore,
) {
    suspend fun search(provider: Provider, query: String): ApiResult<List<AnimeSummary>> {
        if (query.isBlank()) return ApiResult.Success(emptyList())
        return when (provider) {
            Provider.AniList -> anilist.search(query)
            Provider.MyAnimeList -> {
                val token = auth.accessToken(provider) ?: return ApiResult.Unauthorized
                mal.search(query, token)
            }
        }
    }

    suspend fun listEntry(provider: Provider, animeId: Long): ApiResult<ListEntry?> {
        val token = auth.accessToken(provider) ?: return ApiResult.Unauthorized
        return when (provider) {
            Provider.AniList -> anilist.listEntry(animeId, token)
            Provider.MyAnimeList -> mal.listEntry(animeId, token)
        }
    }

    suspend fun updateProgress(
        provider: Provider,
        animeId: Long,
        progress: Int,
        status: String? = null,
    ): ApiResult<Unit> {
        val token = auth.accessToken(provider) ?: return ApiResult.Unauthorized
        return when (provider) {
            Provider.AniList -> anilist.saveProgress(animeId, progress, status, token)
            Provider.MyAnimeList -> mal.updateProgress(animeId, progress, status, token)
        }
    }

    /**
     * Applies the Rust core's sync decision for a detected episode and pushes
     * the update only when the decision says so.
     */
    suspend fun syncDetectedEpisode(
        provider: Provider,
        entry: ListEntry,
        detectedEpisode: Int,
        autoComplete: Boolean,
    ): ApiResult<ProgressDecisionResult> {
        val decision = when (
            val native = core.decideProgress(
                progress = entry.progress,
                total = entry.totalEpisodes ?: -1,
                status = entry.status,
                detected = detectedEpisode,
                autoComplete = autoComplete,
            )
        ) {
            is NativeResult.Success -> native.value
            NativeResult.Unavailable -> return ApiResult.Failure("native core unavailable")
            NativeResult.Error -> return ApiResult.Failure("native core error")
        }

        if (!decision.shouldUpdate) {
            return ApiResult.Success(ProgressDecisionResult(decision, pushed = false))
        }
        return when (
            val result = updateProgress(
                provider = provider,
                animeId = entry.anime.id,
                progress = decision.episode,
                status = decision.status,
            )
        ) {
            is ApiResult.Success -> ApiResult.Success(
                ProgressDecisionResult(decision, pushed = true),
            )

            ApiResult.Unauthorized -> ApiResult.Unauthorized
            ApiResult.RateLimited -> ApiResult.RateLimited
            ApiResult.NetworkError -> ApiResult.NetworkError
            is ApiResult.Failure -> result
        }
    }

    /**
     * Finds the best catalog candidate for a detected title using the Rust
     * matcher. Returns null when nothing passes the confidence threshold.
     */
    suspend fun bestMatch(
        detectedTitle: String,
        candidates: List<AnimeSummary>,
    ): AnimeSummary? {
        if (candidates.isEmpty()) return null
        val titles = candidates.flatMap { candidate ->
            listOf(candidate.title) + candidate.alternativeTitles
        }
        val match = when (val result = core.matchTitle(detectedTitle, titles)) {
            is NativeResult.Success -> result.value
            else -> null
        } ?: return null

        // Map the matched title back to its candidate.
        var remaining = match.index
        for (candidate in candidates) {
            val count = 1 + candidate.alternativeTitles.size
            if (remaining < count) return candidate
            remaining -= count
        }
        return null
    }
}

data class ProgressDecisionResult(
    val decision: com.anipresence.core.ProgressDecision,
    val pushed: Boolean,
)
