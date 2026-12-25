package com.anipresence.sync

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom

data class MalSearchResult(
    val id: Long,
    val title: String,
    val pictureUrl: String,
)

data class MalTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
)

/**
 * MAL PKCE material. MAL supports only the `plain` method:
 * `code_challenge == code_verifier` (43–128 chars). Docs:
 * https://myanimelist.net/apiconfig/references/authorization
 */
object MalPkce {
    private val random = SecureRandom()

    fun newVerifier(length: Int = 96): String {
        require(length in 43..128)
        val bytes = ByteArray(96)
        random.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .take(length)
    }

    fun challengeFor(verifier: String): String = verifier // plain method only

    fun newState(): String = newVerifier(48)
}

/** MyAnimeList REST v2 client (OAuth2 + PKCE, public client, no secret). */
class MalClient(private val clientId: String) {
    companion object {
        const val API_BASE = "https://api.myanimelist.net/v2"
        const val AUTHORIZE_URL = "https://myanimelist.net/v1/oauth2/authorize"
        const val TOKEN_URL = "https://myanimelist.net/v1/oauth2/token"
        const val REDIRECT_URI = "anipresence://mal-auth"
    }

    fun authorizeUrl(verifier: String, state: String): String =
        Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("state", state)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge", MalPkce.challengeFor(verifier))
            .appendQueryParameter("code_challenge_method", "plain")
            .build()
            .toString()

    private fun parseTokens(body: String, what: String): MalTokens {
        val o = JSONObject(body)
        return MalTokens(
            accessToken = o.optString("access_token", ""),
            refreshToken = o.optString("refresh_token", ""),
            expiresInSeconds = o.optLong("expires_in", 3600),
        ).also {
            if (it.accessToken.isBlank()) throw ProviderException("$what: no access token", -1)
        }
    }

    fun exchangeCode(code: String, verifier: String): MalTokens = Http.guardIo("MAL token") {
        val resp = Http.postForm(
            TOKEN_URL,
            mapOf(
                "grant_type" to "authorization_code",
                "client_id" to clientId,
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "code_verifier" to verifier,
            )
        )
        parseTokens(Http.require2xx(resp, "MAL token"), "MAL token")
    }

    fun refresh(refreshToken: String): MalTokens = Http.guardIo("MAL refresh") {
        val resp = Http.postForm(
            TOKEN_URL,
            mapOf(
                "grant_type" to "refresh_token",
                "client_id" to clientId,
                "refresh_token" to refreshToken,
            )
        )
        parseTokens(Http.require2xx(resp, "MAL refresh"), "MAL refresh")
    }

    private fun authHeaders(token: String?): Map<String, String> =
        if (token.isNullOrBlank()) mapOf("X-MAL-CLIENT-ID" to clientId)
        else mapOf("Authorization" to "Bearer $token")

    fun search(token: String?, query: String, limit: Int = 10): List<MalSearchResult> =
        Http.guardIo("MAL search") {
            val url = Uri.parse("$API_BASE/anime").buildUpon()
                .appendQueryParameter("q", query)
                .appendQueryParameter("limit", limit.toString())
                .appendQueryParameter("fields", "main_picture")
                .build().toString()
            val resp = Http.get(url, authHeaders(token))
            val root = JSONObject(Http.require2xx(resp, "MAL search"))
            val data = root.optJSONArray("data") ?: return@guardIo emptyList()
            val out = mutableListOf<MalSearchResult>()
            for (i in 0 until data.length()) {
                val node = data.optJSONObject(i)?.optJSONObject("node") ?: continue
                val pic = node.optJSONObject("main_picture")?.optString("large").orEmpty()
                out += MalSearchResult(
                    id = node.optLong("id"),
                    title = node.optString("title", ""),
                    pictureUrl = pic,
                )
            }
            out
        }

    fun patchProgress(token: String, animeId: Long, progress: Int) {
        Http.guardIo("MAL progress") {
            val resp = Http.patchForm(
                "$API_BASE/anime/$animeId/my_list_status",
                mapOf(
                    "status" to "watching",
                    "num_episodes_watched" to progress.toString(),
                ),
                authHeaders(token),
            )
            Http.require2xx(resp, "MAL progress")
        }
    }
}
