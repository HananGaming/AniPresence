package com.anipresence.core

/**
 * Values exchanged with the Rust core, plus the parsing of its string-encoded
 * JNI results. The wire format uses the ASCII unit separator (`\u001F`) and is
 * documented in `docs/jni.md`.
 *
 * Everything here is pure Kotlin so it can be tested on the JVM.
 */
data class ParsedMedia(
    val title: String,
    val episode: Int?,
    val season: Int?,
)

data class TitleMatch(
    val index: Int,
    val score: Int,
)

data class ProgressDecision(
    val shouldUpdate: Boolean,
    val episode: Int,
    val status: String,
)

data class PresenceInfo(
    val details: String,
    val state: String?,
    val largeText: String?,
    val startTimestamp: Long?,
)

internal object NativeWire {
    private const val SEPARATOR = '\u001F'

    fun parseMedia(encoded: String): ParsedMedia {
        val fields = encoded.split(SEPARATOR)
        return ParsedMedia(
            title = fields.getOrElse(0) { "" },
            episode = fields.getOrNull(1)?.toIntOrNull(),
            season = fields.getOrNull(2)?.toIntOrNull(),
        )
    }

    fun parseMatch(encoded: String): TitleMatch? {
        val fields = encoded.split(SEPARATOR)
        val index = fields.getOrNull(0)?.toIntOrNull() ?: return null
        val score = fields.getOrNull(1)?.toIntOrNull() ?: 0
        return if (index >= 0) TitleMatch(index, score) else null
    }

    fun parseDecision(encoded: String): ProgressDecision {
        val fields = encoded.split(SEPARATOR)
        return ProgressDecision(
            shouldUpdate = fields.getOrElse(0) { "none" } == "update",
            episode = fields.getOrNull(1)?.toIntOrNull() ?: 0,
            status = fields.getOrElse(2) { "watching" },
        )
    }

    fun parsePresence(encoded: String): PresenceInfo {
        val fields = encoded.split(SEPARATOR)
        return PresenceInfo(
            details = fields.getOrElse(0) { "" },
            state = fields.getOrNull(1)?.takeIf { it.isNotEmpty() },
            largeText = fields.getOrNull(2)?.takeIf { it.isNotEmpty() },
            startTimestamp = fields.getOrNull(3)?.toLongOrNull()?.takeIf { it > 0 },
        )
    }
}
