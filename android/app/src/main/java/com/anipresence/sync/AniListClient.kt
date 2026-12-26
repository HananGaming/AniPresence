package com.anipresence.sync

import android.net.Uri
import org.json.JSONObject

data class AniListSearchResult(
    val id: Long,
    val titles: List<String>,
    val coverUrl: String,
    val siteUrl: String,
)

/**
 * AniList GraphQL client. Auth: implicit grant (mobile-recommended, no
 * client secret, ~1-year token, no refresh tokens — reconnect on expiry).
 * Docs: https://docs.anilist.co/
 */
class AniListClient {
    companion object {
        const val GRAPHQL_URL = "https://graphql.anilist.co"
        const val REDIRECT_URI = "anipresence://anilist-auth"
        const val AUTHORIZE_URL = "https://anilist.co/api/v2/oauth/authorize"

        // Docs-exact implicit format: client_id + response_type ONLY.
        // AniList takes the redirect URI from the app settings (must be
        // registered as REDIRECT_URI); sending a redirect_uri parameter
        // makes approval fail with unsupported_grant_type.
        fun authorizeUrl(clientId: String): String =
            Uri.parse(AUTHORIZE_URL).buildUpon()
                .appendQueryParameter("client_id", clientId)
                .appendQueryParameter("response_type", "token")
                .build()
                .toString()
    }

    private fun graphql(
        query: String,
        variables: JSONObject,
        token: String?,
        what: String,
    ): JSONObject = Http.guardIo(what) {
        val body = JSONObject()
            .put("query", query)
            .put("variables", variables)
            .toString()
        val headers = mutableMapOf<String, String>()
        if (!token.isNullOrBlank()) headers["Authorization"] = "Bearer $token"
        val resp = Http.postJson(GRAPHQL_URL, body, headers)
        // GraphQL returns 200 with an errors[] array as well as real HTTP errors.
        val text = Http.require2xx(resp, what)
        val root = JSONObject(text)
        val errors = root.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            val msg = errors.optJSONObject(0)?.optString("message").orEmpty()
            throw ProviderException("$what GraphQL error: $msg", resp.code, retryable = false)
        }
        root.optJSONObject("data") ?: JSONObject()
    }

    fun viewer(token: String): Pair<Long, String> {
        val data = graphql(
            "query { Viewer { id name } }", JSONObject(), token, "AniList Viewer"
        )
        val viewer = data.optJSONObject("Viewer") ?: JSONObject()
        return viewer.optLong("id") to viewer.optString("name", "")
    }

    fun search(token: String?, query: String, perPage: Int = 10): List<AniListSearchResult> {
        val data = graphql(
            """
            query(${'$'}q: String, ${'$'}perPage: Int) {
              Page(perPage: ${'$'}perPage) {
                media(search: ${'$'}q, type: ANIME) {
                  id
                  title { romaji english native }
                  coverImage { extraLarge large }
                  siteUrl
                }
              }
            }
            """.trimIndent(),
            JSONObject().put("q", query).put("perPage", perPage),
            token,
            "AniList search",
        )
        val media = data.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        val out = mutableListOf<AniListSearchResult>()
        for (i in 0 until media.length()) {
            val m = media.optJSONObject(i) ?: continue
            val t = m.optJSONObject("title") ?: JSONObject()
            val titles = listOf(
                t.optString("english"), t.optString("romaji"), t.optString("native")
            ).filter { it.isNotBlank() }
            val cover = m.optJSONObject("coverImage") ?: JSONObject()
            out += AniListSearchResult(
                id = m.optLong("id"),
                titles = titles,
                coverUrl = cover.optString("extraLarge").ifBlank { cover.optString("large") },
                siteUrl = m.optString("siteUrl", ""),
            )
        }
        return out
    }

    /** Idempotent progress write; never sends a lower progress than [progress]. */
    fun saveProgress(token: String, mediaId: Long, progress: Int) {
        graphql(
            """
            mutation(${'$'}mediaId: Int, ${'$'}progress: Int) {
              SaveMediaListEntry(mediaId: ${'$'}mediaId, status: CURRENT, progress: ${'$'}progress) {
                id progress
              }
            }
            """.trimIndent(),
            JSONObject().put("mediaId", mediaId.toInt()).put("progress", progress),
            token,
            "AniList SaveMediaListEntry",
        )
    }
}
