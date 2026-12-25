package com.anipresence.core

/** One normalised media-session snapshot (see detection layer). */
data class PlaybackEvent(
    val packageName: String,
    val title: String = "",
    val displayTitle: String = "",
    val artist: String = "",
    val album: String = "",
    val mediaId: String = "",
    val artUri: String = "",
    val durationMs: Long = -1,
    val positionMs: Long = 0,
    val speed: Float = 0f,
    /** "playing" | "paused" | "buffering" | "stopped" | "none" */
    val state: String = "none",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val source: String = "media_session",
) {
    val isPlaying: Boolean get() = state == "playing"

    /** Fields whose change is meaningful downstream (position alone is not). */
    fun meaningfulKey(): String =
        listOf(packageName, title, displayTitle, artist, album, mediaId, state).joinToString("|")
}

enum class MediaKind(val wire: String) {
    ANIME("anime"),
    MUSIC("music"),
    VIDEO("video"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(w: String): MediaKind = entries.firstOrNull { it.wire == w } ?: UNKNOWN
    }
}

/** Result of analysing a [PlaybackEvent] (Rust core, or Kotlin fallback). */
data class Analysis(
    val kind: MediaKind,
    val series: String,
    val episode: Int?,
    val details: String,
    val state: String,
    val shouldSync: Boolean = false,
    val syncProgress: Int? = null,
)
