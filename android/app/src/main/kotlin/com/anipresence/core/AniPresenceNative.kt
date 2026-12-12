package com.anipresence.core

/**
 * JNI bridge to the Rust core engine (`libanipresence_core.so`).
 *
 * The native library is loaded once when this singleton is initialized. If it
 * is unavailable for the current ABI (for example a debug build without the
 * native build step), [isAvailable] is false and every call returns null
 * instead of crashing. UI code must go through [RustCore] or
 * [RustTitleNormalizer], never call this directly.
 */
object AniPresenceNative : NativeTitleBridge, NativeCoreBridge {
    private const val LIBRARY_NAME = "anipresence_core"

    @Volatile
    private var libraryLoaded = false

    init {
        libraryLoaded = try {
            System.loadLibrary(LIBRARY_NAME)
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override val isAvailable: Boolean
        get() = libraryLoaded

    /**
     * Normalizes [input] with the Rust core, or returns null when the native
     * library is not available on this device/ABI.
     *
     * This is a blocking JNI boundary, not a main-safe API. Use
     * [RustTitleNormalizer.normalizeTitle] from application code.
     */
    override fun normalizeTitle(input: String): String? =
        if (libraryLoaded) nativeNormalizeTitle(input) else null

    override fun parseMedia(title: String, artist: String, album: String): String? =
        if (libraryLoaded) nativeParseMedia(title, artist, album) else null

    override fun matchTitle(query: String, candidates: String): String? =
        if (libraryLoaded) nativeMatchTitle(query, candidates) else null

    override fun decideProgress(
        progress: Int,
        total: Int,
        status: String,
        detected: Int,
        autoComplete: Boolean,
    ): String? = if (libraryLoaded) {
        nativeDecideProgress(progress, total, status, detected, autoComplete)
    } else {
        null
    }

    override fun animePresence(
        title: String,
        episode: Int,
        total: Int,
        paused: Boolean,
        startedAt: Long,
    ): String? = if (libraryLoaded) {
        nativeAnimePresence(title, episode, total, paused, startedAt)
    } else {
        null
    }

    override fun musicPresence(
        track: String,
        artist: String,
        paused: Boolean,
        startedAt: Long,
    ): String? = if (libraryLoaded) {
        nativeMusicPresence(track, artist, paused, startedAt)
    } else {
        null
    }

    override fun discordHandshake(clientId: String): String? =
        if (libraryLoaded) nativeDiscordHandshake(clientId) else null

    override fun discordSetActivity(
        details: String,
        state: String,
        largeText: String,
        startTimestamp: Long,
        pid: Int,
        nonce: String,
    ): String? = if (libraryLoaded) {
        nativeDiscordSetActivity(details, state, largeText, startTimestamp, pid, nonce)
    } else {
        null
    }

    override fun discordClearActivity(pid: Int, nonce: String): String? =
        if (libraryLoaded) nativeDiscordClearActivity(pid, nonce) else null

    // Instance methods of this object: the JNI implementation receives a
    // jobject (the singleton) as its second argument, not a jclass.
    private external fun nativeNormalizeTitle(input: String): String

    private external fun nativeParseMedia(title: String, artist: String, album: String): String

    private external fun nativeMatchTitle(query: String, candidates: String): String

    private external fun nativeDecideProgress(
        progress: Int,
        total: Int,
        status: String,
        detected: Int,
        autoComplete: Boolean,
    ): String

    private external fun nativeAnimePresence(
        title: String,
        episode: Int,
        total: Int,
        paused: Boolean,
        startedAt: Long,
    ): String

    private external fun nativeMusicPresence(
        track: String,
        artist: String,
        paused: Boolean,
        startedAt: Long,
    ): String

    private external fun nativeDiscordHandshake(clientId: String): String

    private external fun nativeDiscordSetActivity(
        details: String,
        state: String,
        largeText: String,
        startTimestamp: Long,
        pid: Int,
        nonce: String,
    ): String

    private external fun nativeDiscordClearActivity(pid: Int, nonce: String): String
}
