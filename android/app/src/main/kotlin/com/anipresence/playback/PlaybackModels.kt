package com.anipresence.playback

/** What kind of media a session carries. */
enum class MediaKind {
    Music,
    Video,
}

/** Where a detection came from. */
enum class PlaybackSource {
    MediaSession,
    Notification,
}

/** One normalized playback observation. */
data class DetectedMedia(
    val packageName: String,
    val appLabel: String,
    /** Cleaned title (episode markers removed). */
    val title: String,
    /** Title exactly as published by the app, kept for corrections. */
    val rawTitle: String,
    val artist: String?,
    val album: String?,
    val episode: Int?,
    val season: Int?,
    val isPlaying: Boolean,
    val positionMs: Long?,
    val durationMs: Long?,
    val kind: MediaKind,
    val source: PlaybackSource,
    val capturedAtMs: Long,
)
