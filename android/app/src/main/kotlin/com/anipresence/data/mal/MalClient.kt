package com.anipresence.data.mal

import com.anipresence.data.account.AccountProfile
import com.anipresence.data.account.Provider
import com.anipresence.data.anime.AnimeSummary
import com.anipresence.data.anime.ListEntry
import com.anipresence.data.anilist.stripHtml
import com.anipresence.data.net.ApiResult
import com.anipresence.data.net.HttpJsonClient
import com.anipresence.data.net.HttpResponse
import com.anipresence.data.net.arrayOrNull
import com.anipresence.data.net.intOrNull
import com.anipresence.data.net.map
import com.anipresence.data.net.objOrNull
import com.anipresence.data.net.stringOrNull
import com.google.gson.JsonObject
import java.net.URLEncoder

/**
 * MyAnimeList REST client (https://api.myanimelist.net/v2).
 *
 * All user-scoped calls use an OAuth bearer token supplied per call. The
 * client never stores or logs tokens.
 */
class MalClient(private val http: HttpJsonClient) {

    suspend fun profile(token: String): ApiResult<AccountProfile> {
        val response = get("$BASE/users/@me", token)
        return response.map { root ->
            AccountProfile(
                provider = Provider.MyAnimeList,
                userId = root.intOrNull("id")?.toLong(),
                userName = root.stringOrNull("name").orEmpty(),
                avatarUrl = root.objOrNull("picture")?.stringOrNull("url"),
            )
        }
    }

    suspend fun search(query: String, token: String): ApiResult<List<AnimeSummary>> {
        val url = "$BASE/anime?q=${encode(query)}&limit=20&nsfw=false" +
            "&fields=id,title,main_picture,alternative_titles,synopsis,num_episodes"
        return get(url, token).map { root ->
            root.arrayOrNull("data")
                ?.mapNotNull { element ->
                    val node = element.takeIf { it.isJsonObject }
                        ?.asJsonObject
                        ?.objOrNull("node")
                        ?: return@mapNotNull null
                    summary(node)
                }
                .orEmpty()
        }
    }

    suspend fun listEntry(animeId: Long, token: String): ApiResult<ListEntry?> {
        val url = "$BASE/anime/$animeId" +
            "?fields=id,title,main_picture,num_episodes,my_list_status"
        return get(url, token).map { root ->
            val status = root.objOrNull("my_list_status") ?: return@map null
            ListEntry(
                anime = summary(root),
                progress = status.intOrNull("num_episodes_watched") ?: 0,
                totalEpisodes = root.intOrNull("num_episodes"),
                status = malStatusToDomain(status.stringOrNull("status")),
            )
        }
    }

    suspend fun updateProgress(
        animeId: Long,
        progress: Int,
        status: String?,
        token: String,
    ): ApiResult<Unit> {
        val body = buildString {
            append("num_watched_episodes=").append(progress)
            if (status != null) {
                append("&status=").append(domainStatusToMal(status))
            }
        }
        val response = http.request(
            url = "$BASE/anime/$animeId/my_list_status",
            method = "PATCH",
            body = body,
            contentType = FORM_CONTENT_TYPE,
            headers = authHeaders(token),
        )
        return response.toResult { }
    }

    private suspend fun get(url: String, token: String): ApiResult<JsonObject> =
        http.request(url = url, headers = authHeaders(token)).toResult { it }

    private fun authHeaders(token: String): Map<String, String> =
        mapOf("Authorization" to "Bearer $token")

    private fun <T> HttpResponse.toResult(transform: (JsonObject) -> T): ApiResult<T> =
        when (this) {
            is HttpResponse.Success -> {
                val root = body.takeIf { it.isJsonObject }?.asJsonObject
                if (root != null) {
                    ApiResult.Success(transform(root))
                } else {
                    ApiResult.Failure("unexpected response")
                }
            }

            is HttpResponse.HttpError -> when (code) {
                401, 403 -> ApiResult.Unauthorized
                429 -> ApiResult.RateLimited
                else -> ApiResult.Failure("HTTP $code")
            }

            HttpResponse.NetworkError -> ApiResult.NetworkError
        }

    private fun summary(node: JsonObject): AnimeSummary {
        val title = node.stringOrNull("title").orEmpty()
        val alternative = node.objOrNull("alternative_titles")
        val alternatives = buildList {
            alternative?.stringOrNull("en")?.let(::add)
            alternative?.stringOrNull("ja")?.let(::add)
            alternative?.arrayOrNull("synonyms")
                ?.mapNotNull { it.takeIf { item -> item.isJsonPrimitive }?.asString }
                ?.forEach(::add)
        }.filter { it != title }.distinct()
        return AnimeSummary(
            provider = Provider.MyAnimeList,
            id = node.intOrNull("id")?.toLong() ?: 0L,
            title = title,
            alternativeTitles = alternatives,
            episodes = node.intOrNull("num_episodes"),
            coverUrl = node.objOrNull("main_picture")?.stringOrNull("large")
                ?: node.objOrNull("main_picture")?.stringOrNull("medium"),
            description = node.stringOrNull("synopsis")?.stripHtml(),
        )
    }

    private fun malStatusToDomain(status: String?): String = when (status) {
        "watching" -> "watching"
        "completed" -> "completed"
        "on_hold" -> "paused"
        "dropped" -> "dropped"
        "plan_to_watch" -> "planning"
        else -> "watching"
    }

    private fun domainStatusToMal(status: String): String = when (status) {
        "completed" -> "completed"
        "paused" -> "on_hold"
        "dropped" -> "dropped"
        "planning" -> "plan_to_watch"
        else -> "watching"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val BASE = "https://api.myanimelist.net/v2"
        const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded"
    }
}
