package com.anipresence.data.account

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Parsed OAuth redirect parameters. */
sealed interface OAuthRedirect {
    data class Params(val values: Map<String, String>) : OAuthRedirect

    data object Invalid : OAuthRedirect
}

/** Provider-specific OAuth URL building and redirect parsing. */
object OAuthUrls {
    const val ANILIST_REDIRECT = "anipresence://oauth/anilist"
    const val MAL_REDIRECT = "anipresence://oauth/mal"

    const val ANILIST_AUTHORIZE = "https://anilist.co/api/v2/oauth/authorize"
    const val MAL_AUTHORIZE = "https://myanimelist.net/v1/oauth2/authorize"
    const val MAL_TOKEN = "https://myanimelist.net/v1/oauth2/token"

    fun redirectUri(provider: Provider): String = when (provider) {
        Provider.AniList -> ANILIST_REDIRECT
        Provider.MyAnimeList -> MAL_REDIRECT
    }

    fun anilistAuthorizeUrl(clientId: String): String =
        "$ANILIST_AUTHORIZE?client_id=${encode(clientId)}&response_type=token"

    fun malAuthorizeUrl(clientId: String, state: String, codeChallenge: String): String =
        "$MAL_AUTHORIZE?response_type=code" +
            "&client_id=${encode(clientId)}" +
            "&state=${encode(state)}" +
            "&redirect_uri=${encode(MAL_REDIRECT)}" +
            "&code_challenge=${encode(codeChallenge)}" +
            "&code_challenge_method=plain"

    fun malTokenBody(clientId: String, code: String, codeVerifier: String): String =
        "client_id=${encode(clientId)}" +
            "&grant_type=authorization_code" +
            "&code=${encode(code)}" +
            "&redirect_uri=${encode(MAL_REDIRECT)}" +
            "&code_verifier=${encode(codeVerifier)}"

    fun malRefreshBody(clientId: String, refreshToken: String): String =
        "client_id=${encode(clientId)}" +
            "&grant_type=refresh_token" +
            "&refresh_token=${encode(refreshToken)}"

    /** Parses query parameters (or the fragment for implicit grants). */
    fun parseRedirect(uri: String): OAuthRedirect {
        val parsed = try {
            URI(uri)
        } catch (_: Exception) {
            return OAuthRedirect.Invalid
        }
        val raw = parsed.rawQuery ?: parsed.rawFragment ?: return OAuthRedirect.Invalid
        val values = raw.split('&')
            .mapNotNull { pair ->
                val index = pair.indexOf('=')
                if (index <= 0) return@mapNotNull null
                val key = decode(pair.substring(0, index))
                val value = decode(pair.substring(index + 1))
                key to value
            }
            .toMap()
        return if (values.isEmpty()) OAuthRedirect.Invalid else OAuthRedirect.Params(values)
    }

    /** Provider encoded in an `anipresence://oauth/<provider>` redirect. */
    fun providerFromRedirect(uri: String): Provider? {
        val parsed = try {
            URI(uri)
        } catch (_: Exception) {
            return null
        }
        if (parsed.scheme?.equals("anipresence", ignoreCase = true) != true) return null
        if (parsed.host?.equals("oauth", ignoreCase = true) != true) return null
        val path = parsed.path?.trim('/') ?: return null
        return Provider.fromId(path)
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: IllegalArgumentException) {
        value
    }
}
