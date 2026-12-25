package com.anipresence.core

import org.json.JSONObject

/**
 * Turns a [PlaybackEvent] into an [Analysis] via the Rust core (JNI JSON),
 * with a pure-Kotlin fallback that mirrors the Rust rules. The fallback
 * keeps the app functional when `libanipresence_core.so` is absent and is
 * unit-tested on the host.
 */
object Analyzer {

    fun analyze(
        event: PlaybackEvent,
        currentProviderProgress: Int = -1,
        matchConfidence: Double = 0.0,
        userConfirmed: Boolean = false,
        matchTitle: String = "",
    ): Analysis {
        tryNative(event, currentProviderProgress, matchConfidence, userConfirmed, matchTitle)
            ?.let { return it }
        return fallbackAnalyze(
            event, currentProviderProgress, matchConfidence, userConfirmed, matchTitle
        )
    }

    private fun tryNative(
        event: PlaybackEvent,
        currentProviderProgress: Int,
        matchConfidence: Double,
        userConfirmed: Boolean,
        matchTitle: String,
    ): Analysis? = try {
        val input = JSONObject()
            .put("packageName", event.packageName)
            .put("title", event.title)
            .put("displayTitle", event.displayTitle)
            .put("artist", event.artist)
            .put("album", event.album)
            .put("mediaId", event.mediaId)
            .put("durationMs", event.durationMs)
            .put("positionMs", event.positionMs)
            .put("playbackState", event.state)
            .put("currentProviderProgress", currentProviderProgress)
            .put("matchConfidence", matchConfidence)
            .put("userConfirmed", userConfirmed)
            .put("matchTitle", matchTitle)
        val out = NativeCoreBridge.analyze(input.toString()) ?: return null
        val o = JSONObject(out)
        Analysis(
            kind = MediaKind.fromWire(o.optString("kind", "unknown")),
            series = o.optString("series", ""),
            episode = if (o.has("episode") && !o.isNull("episode")) o.optInt("episode") else null,
            details = truncateDiscord(o.optString("details", "")),
            state = truncateDiscord(o.optString("state", "")),
            shouldSync = o.optBoolean("shouldSync", false),
            syncProgress = if (o.has("syncProgress") && !o.isNull("syncProgress")) {
                o.optInt("syncProgress")
            } else {
                null
            },
        )
    } catch (t: Throwable) {
        null
    }

    // ---- Pure-Kotlin fallback (mirrors rust/src rules) -------------------

    private val MUSIC_PACKAGES = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music",
        "com.apple.android.music", "com.soundcloud.android", "deezer.android.app",
        "com.aspiro.tidal", "com.amazon.mp3", "com.pandora.android", "fm.last.android",
    )
    private val VIDEO_PACKAGES = setOf(
        "com.crunchyroll.crunchyroid", "com.netflix.mediaclient", "com.hulu.plus",
        "com.disney.disneyplus", "com.google.android.youtube", "com.brave.browser",
        "com.android.chrome", "org.mozilla.firefox", "com.microsoft.emmx",
        "org.videolan.vlc", "is.xyz.mpv",
    )
    private val IGNORED_PACKAGES = setOf(
        "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.dialer", "com.android.server.telecom", "com.discord",
    )

    fun fallbackClassify(event: PlaybackEvent): MediaKind {
        val pkg = event.packageName
        if (pkg in IGNORED_PACKAGES) return MediaKind.UNKNOWN
        if (pkg in MUSIC_PACKAGES) return MediaKind.MUSIC
        val episodic = parseEpisodeFallback(event.displayTitle) != null ||
            parseEpisodeFallback(event.title) != null
        if (pkg in VIDEO_PACKAGES) return if (episodic) MediaKind.ANIME else MediaKind.VIDEO
        if (event.mediaId.startsWith("spotify:track:") || event.mediaId.contains(":track:")) {
            return MediaKind.MUSIC
        }
        if (event.artist.isNotBlank() && event.album.isNotBlank()) return MediaKind.MUSIC
        if (episodic) return MediaKind.ANIME
        val hasTitle = event.title.isNotBlank() || event.displayTitle.isNotBlank()
        if (hasTitle && event.durationMs in 1..(10 * 60 * 1000) && event.artist.isNotBlank()) {
            return MediaKind.MUSIC
        }
        if (hasTitle && event.durationMs >= 10 * 60 * 1000) return MediaKind.VIDEO
        if (hasTitle && event.artist.isNotBlank()) return MediaKind.MUSIC
        return MediaKind.UNKNOWN
    }

    data class EpisodeFallback(val series: String, val episode: Int)

    private val seasonEp = Regex("""(?is)^(.+?)[\s\-]*S(\d{1,2})E(\d{1,3})\b.*$""")
    private val markerEp = Regex("""(?is)^(.+?)\s*(?:episode|ep\.?)\s*#?(\d{1,4})\b.*$""")
    private val trailingEp = Regex("""(?is)^(.+?)\s*-\s*(\d{1,4})\s*(?:END)?\s*$""")

    fun parseEpisodeFallback(raw: String): EpisodeFallback? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        seasonEp.matchEntire(t)?.let { m ->
            val series = cleanSeries(m.groupValues[1])
            val ep = m.groupValues[3].toIntOrNull()
            if (series.isNotEmpty() && ep != null && ep > 0) return EpisodeFallback(series, ep)
        }
        markerEp.matchEntire(t)?.let { m ->
            val series = cleanSeries(m.groupValues[1])
            val ep = m.groupValues[2].toIntOrNull()
            if (series.isNotEmpty() && ep != null && ep > 0) return EpisodeFallback(series, ep)
        }
        trailingEp.matchEntire(t)?.let { m ->
            val series = cleanSeries(m.groupValues[1])
            val ep = m.groupValues[2].toIntOrNull()
            if (series.length >= 2 && !series.last().isDigit() && ep != null && ep > 0) {
                return EpisodeFallback(series, ep)
            }
        }
        return null
    }

    private fun cleanSeries(s: String): String =
        s.replace(Regex("\\[.*?]"), " ")
            .substringBefore("(")
            .trim()
            .trimEnd('-', '–', '—', ':', '|', ' ')
            .trim()

    fun fallbackAnalyze(
        event: PlaybackEvent,
        currentProviderProgress: Int,
        matchConfidence: Double,
        userConfirmed: Boolean,
        matchTitle: String,
    ): Analysis {
        val kind = fallbackClassify(event)
        val parsed = parseEpisodeFallback(event.displayTitle)
            ?: parseEpisodeFallback(event.title)
        val series = matchTitle.ifBlank {
            parsed?.series
                ?: event.displayTitle.ifBlank { event.title }.trim()
        }
        val (details, stateRaw) = when (kind) {
            MediaKind.ANIME -> series to listOfNotNull(
                parsed?.let { "Episode ${it.episode}" },
                sourceLabel(event.packageName).ifBlank { null },
            ).joinToString(" · ")
            MediaKind.MUSIC -> event.title to listOf(event.artist, event.album)
                .filter { it.isNotBlank() }.joinToString(" — ")
            MediaKind.VIDEO -> (event.displayTitle.ifBlank { event.title }) to
                sourceLabel(event.packageName)
            MediaKind.UNKNOWN -> event.title to sourceLabel(event.packageName)
        }
        val state = truncateDiscord(
            if (event.state == "paused") {
                if (stateRaw.isBlank()) "Paused" else "Paused · $stateRaw"
            } else {
                stateRaw
            }
        )
        val fraction = fractionWatched(event.positionMs, event.durationMs)
        val shouldSync = kind == MediaKind.ANIME && parsed != null && shouldSync(
            currentProviderProgress.coerceAtLeast(0), parsed.episode,
            fraction, matchConfidence, userConfirmed,
        )
        return Analysis(
            kind = kind,
            series = series,
            episode = parsed?.episode,
            details = truncateDiscord(details),
            state = state,
            shouldSync = shouldSync,
            syncProgress = if (shouldSync) parsed?.episode else null,
        )
    }

    fun sourceLabel(packageName: String): String = when (packageName) {
        "com.spotify.music" -> "Spotify"
        "com.google.android.apps.youtube.music" -> "YouTube Music"
        "com.apple.android.music" -> "Apple Music"
        "com.google.android.youtube" -> "YouTube"
        "com.crunchyroll.crunchyroid" -> "Crunchyroll"
        "com.netflix.mediaclient" -> "Netflix"
        "com.android.chrome" -> "Chrome"
        "org.mozilla.firefox" -> "Firefox"
        "com.brave.browser" -> "Brave"
        "org.videolan.vlc" -> "VLC"
        "com.soundcloud.android" -> "SoundCloud"
        "deezer.android.app" -> "Deezer"
        "com.aspiro.tidal" -> "Tidal"
        "com.amazon.mp3" -> "Amazon Music"
        else -> ""
    }

    fun fractionWatched(positionMs: Long, durationMs: Long): Double =
        if (durationMs <= 0 || positionMs <= 0) 0.0
        else (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)

    fun shouldSync(
        currentRemoteProgress: Int,
        episode: Int,
        fraction: Double,
        confidence: Double,
        userConfirmed: Boolean,
    ): Boolean {
        if (episode <= 0 || episode <= currentRemoteProgress) return false
        if (!userConfirmed && confidence < 0.8) return false
        return fraction.isFinite() && fraction >= 0.8
    }

    fun truncateDiscord(s: String, max: Int = 128): String =
        if (s.length <= max) s else s.take(max).trimEnd()

    /** Mirrors Rust `normalize_title` (for DB keys / match scoring). */
    fun normalizeTitle(raw: String): String =
        raw.lowercase()
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}
