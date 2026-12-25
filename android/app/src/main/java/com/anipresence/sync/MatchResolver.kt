package com.anipresence.sync

import android.content.Context
import com.anipresence.BuildConfig
import com.anipresence.core.Analyzer
import com.anipresence.core.PlaybackEvent

/**
 * Resolves a detected series to AniList/MAL entries and persists the
 * mapping. Runs on a background thread (blocking HTTP). Scoring is
 * conservative: exact normalised title match = high confidence, weak
 * matches are still stored for presence metadata but flagged low
 * confidence so the sync decision refuses to write progress for them
 * (see `Analyzer.shouldSync`).
 */
class MatchResolver(context: Context) {
    private val appContext = context.applicationContext
    private val db = MediaDbHelper(appContext)
    private val vault = TokenVault(appContext)
    private val aniList = AniListClient()
    private val mal = MalClient(BuildConfig.MAL_CLIENT_ID)

    data class Resolution(
        val mapping: MappingRecord?,
        /** 0..1 confidence of the best provider match. */
        val confidence: Double,
        val userConfirmed: Boolean,
    )

    fun resolve(event: PlaybackEvent, series: String): Resolution {
        val norm = Analyzer.normalizeTitle(series)
        if (norm.isBlank()) return Resolution(null, 0.0, false)

        db.findMapping(event.packageName, norm)?.let {
            return Resolution(it, 1.0, userConfirmed = true)
        }

        val anilistToken = vault.get(TokenVault.ANILIST_TOKEN)
        val malToken = vault.get(TokenVault.MAL_ACCESS_TOKEN)
        var bestScore = 0.0
        var anilistId = 0L
        var anilistUrl = ""
        var coverUrl = ""
        var canonicalTitle = series

        if (!anilistToken.isNullOrBlank()) {
            try {
                val results = aniList.search(anilistToken, series)
                val scored = results.map { r ->
                    r to bestScoreFor(norm, r.titles)
                }.maxByOrNull { it.second }
                if (scored != null && scored.second >= 0.6) {
                    bestScore = maxOf(bestScore, scored.second)
                    anilistId = scored.first.id
                    anilistUrl = scored.first.siteUrl
                    coverUrl = scored.first.coverUrl
                    canonicalTitle = scored.first.titles.firstOrNull() ?: series
                }
            } catch (_: Throwable) {
                // Offline / unauthenticated: MAL may still resolve below.
            }
        }

        var malId = 0L
        var malUrl = ""
        if (!malToken.isNullOrBlank() && BuildConfig.MAL_CLIENT_ID.isNotBlank()) {
            try {
                val results = mal.search(malToken, series)
                val scored = results.map { r ->
                    r to bestScoreFor(norm, listOf(r.title))
                }.maxByOrNull { it.second }
                if (scored != null && scored.second >= 0.6) {
                    bestScore = maxOf(bestScore, scored.second)
                    malId = scored.first.id
                    malUrl = "https://myanimelist.net/anime/${scored.first.id}"
                    if (coverUrl.isBlank()) coverUrl = scored.first.pictureUrl
                    if (anilistId == 0L) canonicalTitle = scored.first.title
                }
            } catch (_: Throwable) {
            }
        }

        if (anilistId == 0L && malId == 0L) return Resolution(null, 0.0, false)

        val rec = MappingRecord(
            packageName = event.packageName,
            seriesNorm = norm,
            seriesTitle = canonicalTitle,
            anilistId = anilistId,
            malId = malId,
            coverUrl = coverUrl,
            anilistUrl = anilistUrl,
            malUrl = malUrl,
        )
        db.upsertMapping(rec)
        // Found by exact/strong title match on this device; treat as
        // confirmed only at the high-confidence threshold. Weaker
        // matches still get presence metadata but must not auto-sync.
        val confirmed = bestScore >= 0.95
        return Resolution(rec, bestScore, userConfirmed = confirmed)
    }

    private fun bestScoreFor(seriesNorm: String, titles: List<String>): Double {
        var best = 0.0
        for (t in titles) {
            val n = Analyzer.normalizeTitle(t)
            if (n == seriesNorm) return 0.95
            if (seriesNorm.isNotBlank() && (n.contains(seriesNorm) || seriesNorm.contains(n))) {
                best = maxOf(best, 0.6)
            }
        }
        return best
    }
}
