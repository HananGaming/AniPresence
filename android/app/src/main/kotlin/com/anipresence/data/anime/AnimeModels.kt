package com.anipresence.data.anime

import com.anipresence.data.account.Provider

/** Provider-independent anime summary used by search, detection and presence. */
data class AnimeSummary(
    val provider: Provider,
    val id: Long,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    val episodes: Int? = null,
    val coverUrl: String? = null,
    val description: String? = null,
)

/** The user's list entry for one anime. */
data class ListEntry(
    val anime: AnimeSummary,
    val progress: Int,
    val totalEpisodes: Int?,
    val status: String,
)
