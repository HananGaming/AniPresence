package com.anipresence.data.anilist

import com.anipresence.data.account.AccountProfile
import com.anipresence.data.account.Provider
import com.anipresence.data.anime.AnimeSummary
import com.anipresence.data.anime.ListEntry
import com.anipresence.data.net.ApiResult
import com.anipresence.data.net.HttpJsonClient
import com.anipresence.data.net.HttpResponse
import com.anipresence.data.net.intOrNull
import com.anipresence.data.net.objOrNull
import com.anipresence.data.net.arrayOrNull
import com.anipresence.data.net.map
import com.anipresence.data.net.stringOrNull
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * AniList GraphQL client (https://graphql.anilist.co).
 *
 * Public queries work without a token; list mutations require one. Tokens are
 * passed per call and never stored here.
 */
class AniListClient(private val http: HttpJsonClient) {

    suspend fun viewer(token: String): ApiResult<AccountProfile> {
        val data = graphql(VIEWER_QUERY, variables = null, token = token)
        return data.map { root ->
            val viewer = root.objOrNull("Viewer") ?: error("missing Viewer")
            AccountProfile(
                provider = Provider.AniList,
                userId = viewer.intOrNull("id")?.toLong(),
                userName = viewer.stringOrNull("name").orEmpty(),
                avatarUrl = viewer.objOrNull("avatar")?.stringOrNull("large"),
            )
        }
    }

    suspend fun search(query: String): ApiResult<List<AnimeSummary>> {
        val variables = JsonObject().apply { addProperty("search", query) }
        val data = graphql(SEARCH_QUERY, variables, token = null)
        return data.map { root ->
            root.objOrNull("Page")
                ?.arrayOrNull("media")
                ?.mapNotNull { element -> mediaSummary(element) }
                .orEmpty()
        }
    }

    suspend fun listEntry(mediaId: Long, token: String): ApiResult<ListEntry?> {
        val variables = JsonObject().apply { addProperty("mediaId", mediaId) }
        val data = graphql(LIST_ENTRY_QUERY, variables, token = token)
        return data.map { root ->
            val media = root.objOrNull("Media") ?: return@map null
            val entry = media.objOrNull("mediaListEntry") ?: return@map null
            ListEntry(
                anime = AnimeSummary(
                    provider = Provider.AniList,
                    id = mediaId,
                    title = media.objOrNull("title")?.stringOrNull("userPreferred")
                        ?: "AniList #$mediaId",
                    episodes = media.intOrNull("episodes"),
                ),
                progress = entry.intOrNull("progress") ?: 0,
                totalEpisodes = media.intOrNull("episodes"),
                status = anilistStatusToDomain(entry.stringOrNull("status")),
            )
        }
    }

    suspend fun saveProgress(
        mediaId: Long,
        progress: Int,
        status: String?,
        token: String,
    ): ApiResult<Unit> {
        val query = if (status != null) SAVE_PROGRESS_WITH_STATUS else SAVE_PROGRESS
        val variables = JsonObject().apply {
            addProperty("mediaId", mediaId)
            addProperty("progress", progress)
            if (status != null) addProperty("status", domainStatusToAniList(status))
        }
        return graphql(query, variables, token).map { }
    }

    private suspend fun graphql(
        query: String,
        variables: JsonObject?,
        token: String?,
    ): ApiResult<JsonObject> {
        val payload = JsonObject().apply {
            addProperty("query", query)
            if (variables != null) add("variables", variables)
        }
        val headers = buildMap {
            if (!token.isNullOrBlank()) put("Authorization", "Bearer $token")
        }
        return when (
            val response = http.request(
                url = ENDPOINT,
                method = "POST",
                body = payload.toString(),
                contentType = "application/json",
                headers = headers,
            )
        ) {
            is HttpResponse.Success -> {
                val root = response.body as? JsonObject
                    ?: return ApiResult.Failure("unexpected response")
                val errors = root.arrayOrNull("errors")
                if (errors != null && !errors.isEmpty) {
                    val message = errors.firstOrNull()
                        ?.takeIf { it.isJsonObject }
                        ?.asJsonObject
                        ?.stringOrNull("message")
                    return if (message?.contains("token", ignoreCase = true) == true) {
                        ApiResult.Unauthorized
                    } else {
                        ApiResult.Failure(message)
                    }
                }
                root.objOrNull("data")?.let { ApiResult.Success(it) }
                    ?: ApiResult.Failure("empty GraphQL data")
            }

            is HttpResponse.HttpError -> when (response.code) {
                401, 403 -> ApiResult.Unauthorized
                429 -> ApiResult.RateLimited
                else -> ApiResult.Failure("HTTP ${response.code}")
            }

            HttpResponse.NetworkError -> ApiResult.NetworkError
        }
    }

    private fun mediaSummary(element: JsonElement): AnimeSummary? {
        if (!element.isJsonObject) return null
        val media = element.asJsonObject
        val title = media.objOrNull("title")
        val primary = title?.stringOrNull("userPreferred")
            ?: title?.stringOrNull("romaji")
            ?: title?.stringOrNull("english")
            ?: title?.stringOrNull("native")
            ?: return null
        val alternatives = buildList {
            title?.stringOrNull("romaji")?.let(::add)
            title?.stringOrNull("english")?.let(::add)
            title?.stringOrNull("native")?.let(::add)
            media.arrayOrNull("synonyms")
                ?.mapNotNull { it.stringOrNull() }
                ?.forEach(::add)
        }.filter { it != primary }
            .distinct()
        return AnimeSummary(
            provider = Provider.AniList,
            id = media.intOrNull("id")?.toLong() ?: return null,
            title = primary,
            alternativeTitles = alternatives,
            episodes = media.intOrNull("episodes"),
            coverUrl = media.objOrNull("coverImage")?.stringOrNull("large"),
            description = media.stringOrNull("description")?.stripHtml(),
        )
    }

    private fun anilistStatusToDomain(status: String?): String = when (status) {
        "CURRENT" -> "watching"
        "COMPLETED" -> "completed"
        "PAUSED" -> "paused"
        "DROPPED" -> "dropped"
        "PLANNING" -> "planning"
        "REPEATING" -> "repeating"
        else -> "watching"
    }

    private fun domainStatusToAniList(status: String): String = when (status) {
        "completed" -> "COMPLETED"
        "paused" -> "PAUSED"
        "dropped" -> "DROPPED"
        "planning" -> "PLANNING"
        "repeating" -> "REPEATING"
        else -> "CURRENT"
    }

    private companion object {
        const val ENDPOINT = "https://graphql.anilist.co"

        val VIEWER_QUERY = """
            query Viewer {
              Viewer { id name avatar { large } }
            }
        """.trimIndent()

        val SEARCH_QUERY = """
            query Search(${'$'}search: String) {
              Page(perPage: 20) {
                media(search: ${'$'}search, type: ANIME, sort: SEARCH_MATCH, isAdult: false) {
                  id
                  title { romaji english native userPreferred }
                  synonyms
                  episodes
                  coverImage { large }
                  description(asHtml: false)
                }
              }
            }
        """.trimIndent()

        val LIST_ENTRY_QUERY = """
            query ListEntry(${'$'}mediaId: Int) {
              Media(id: ${'$'}mediaId, type: ANIME) {
                id
                episodes
                title { userPreferred }
                mediaListEntry { progress status score }
              }
            }
        """.trimIndent()

        val SAVE_PROGRESS = """
            mutation SaveProgress(${'$'}mediaId: Int, ${'$'}progress: Int) {
              SaveMediaListEntry(mediaId: ${'$'}mediaId, progress: ${'$'}progress) {
                id progress status
              }
            }
        """.trimIndent()

        val SAVE_PROGRESS_WITH_STATUS = """
            mutation SaveProgress(${'$'}mediaId: Int, ${'$'}progress: Int, ${'$'}status: MediaListStatus) {
              SaveMediaListEntry(mediaId: ${'$'}mediaId, progress: ${'$'}progress, status: ${'$'}status) {
                id progress status
              }
            }
        """.trimIndent()
    }
}

/** Removes the HTML tags AniList returns in descriptions. */
fun String.stripHtml(): String =
    replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()
