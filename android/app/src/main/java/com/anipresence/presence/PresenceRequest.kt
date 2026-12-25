package com.anipresence.presence

/**
 * Everything needed to publish one Discord `Activity`.
 * Empty strings mean "leave unset". Timestamps are Unix seconds (0 = unset);
 * end-set means countdown, start-only means count-up (Discord semantics).
 */
data class PresenceRequest(
    /** Mirrors the C++ bridge switch: 0=Playing, 1=Listening, 2=Watching. */
    val type: Int = TYPE_WATCHING,
    val name: String = "",
    val details: String = "",
    val state: String = "",
    val startSeconds: Long = 0,
    val endSeconds: Long = 0,
    val largeImage: String = "",
    val largeText: String = "",
    val largeUrl: String = "",
    val smallImage: String = "",
    val smallText: String = "",
    val smallUrl: String = "",
    val detailsUrl: String = "",
    val stateUrl: String = "",
    val buttons: List<Pair<String, String>> = emptyList(),
) {
    /** Dedup key: everything except the ticking timestamps. */
    fun signature(): String = listOf(
        type, name, details, state, largeImage, largeText, largeUrl,
        smallImage, smallText, smallUrl, detailsUrl,
        buttons.joinToString(",") { "${it.first}->${it.second}" },
    ).joinToString("|")

    companion object {
        const val TYPE_PLAYING = 0
        const val TYPE_LISTENING = 1
        const val TYPE_WATCHING = 2
    }
}
