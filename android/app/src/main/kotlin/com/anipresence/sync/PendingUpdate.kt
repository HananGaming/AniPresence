package com.anipresence.sync

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * One progress update waiting to be pushed to a provider.
 *
 * [provider] is a `Provider.id`, [animeId] the provider's media id and
 * [episode] the highest detected episode.
 */
data class PendingUpdate(
    val provider: String,
    val animeId: Long,
    val animeTitle: String,
    val episode: Int,
    val status: String? = null,
    val createdAtMs: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

/** Pure JSON codec, kept separate from DataStore so it is JVM-testable. */
object SyncQueueCodec {
    private val gson = Gson()
    private val listType = TypeToken.getParameterized(
        List::class.java,
        PendingUpdate::class.java,
    ).type

    fun encode(updates: List<PendingUpdate>): String = gson.toJson(updates)

    fun decode(raw: String?): List<PendingUpdate> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            gson.fromJson<List<PendingUpdate>>(raw, listType).orEmpty()
                .filter { it.animeId > 0 && it.episode > 0 && it.provider.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
