package com.anipresence.data.account

import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.net.HttpJsonClient
import com.anipresence.data.net.HttpResponse
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Outcome of asking for an authorization URL. */
sealed interface AuthStart {
    data class Ready(val url: String) : AuthStart

    data class MissingClientId(val provider: Provider) : AuthStart
}

/** Outcome of handling an OAuth redirect. */
sealed interface AuthCompletion {
    data class Connected(val provider: Provider) : AuthCompletion

    data class Failed(val provider: Provider?, val reason: String) : AuthCompletion
}

/**
 * Owns the OAuth flows and token lifecycle for both providers.
 *
 * - AniList uses the implicit grant (token in the redirect fragment); tokens
 *   are long-lived and cannot be refreshed.
 * - MyAnimeList uses the authorization-code grant with PKCE (`plain`, the only
 *   method MAL supports) and refresh tokens.
 *
 * Tokens go straight to [SecureTokenStore]; they are never logged or
 * returned to the UI layer.
 */
class AuthRepository(
    private val preferences: UserPreferencesRepository,
    private val tokenStore: SecureTokenStore,
    private val http: HttpJsonClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private data class PendingFlow(
        val provider: Provider,
        val clientId: String,
        val state: String?,
        val verifier: String?,
    )

    @Volatile
    private var pending: PendingFlow? = null

    private val refreshMutex = Mutex()

    suspend fun authorizationUrl(provider: Provider): AuthStart {
        val clientId = clientId(provider)
        if (clientId.isBlank()) {
            return AuthStart.MissingClientId(provider)
        }
        return when (provider) {
            Provider.AniList -> {
                pending = PendingFlow(provider, clientId, state = null, verifier = null)
                AuthStart.Ready(OAuthUrls.anilistAuthorizeUrl(clientId))
            }

            Provider.MyAnimeList -> {
                val state = Pkce.generateState()
                val verifier = Pkce.generateVerifier()
                pending = PendingFlow(provider, clientId, state, verifier)
                AuthStart.Ready(
                    OAuthUrls.malAuthorizeUrl(
                        clientId = clientId,
                        state = state,
                        codeChallenge = Pkce.challenge(verifier),
                    ),
                )
            }
        }
    }

    /** Handles `anipresence://oauth/<provider>?...#...` redirects. */
    suspend fun completeAuthorization(uri: String): AuthCompletion {
        val provider = OAuthUrls.providerFromRedirect(uri)
            ?: return AuthCompletion.Failed(null, "unknown redirect")
        val flow = pending
        val redirect = OAuthUrls.parseRedirect(uri)
        pending = null

        if (redirect !is OAuthRedirect.Params) {
            return AuthCompletion.Failed(provider, "malformed redirect")
        }
        redirect.values["error"]?.let { error ->
            return AuthCompletion.Failed(provider, error)
        }
        if (flow == null || flow.provider != provider) {
            return AuthCompletion.Failed(provider, "no pending authorization")
        }

        return when (provider) {
            Provider.AniList -> completeAniList(flow, redirect.values)
            Provider.MyAnimeList -> completeMal(flow, redirect.values)
        }
    }

    private suspend fun completeAniList(
        flow: PendingFlow,
        values: Map<String, String>,
    ): AuthCompletion {
        val accessToken = values["access_token"]
            ?: return AuthCompletion.Failed(Provider.AniList, "missing access token")
        val expiresIn = values["expires_in"]?.toLongOrNull()
        val tokens = AuthTokens(
            accessToken = accessToken,
            expiresAtEpochMs = expiresIn?.let { clock() + it * 1000L },
        )
        val saved = withContext(ioDispatcher) { tokenStore.save(Provider.AniList, tokens) }
        return if (saved) {
            AuthCompletion.Connected(Provider.AniList)
        } else {
            AuthCompletion.Failed(Provider.AniList, "could not store token")
        }
    }

    private suspend fun completeMal(
        flow: PendingFlow,
        values: Map<String, String>,
    ): AuthCompletion {
        val state = values["state"]
        if (flow.state != null && state != flow.state) {
            return AuthCompletion.Failed(Provider.MyAnimeList, "state mismatch")
        }
        val code = values["code"]
            ?: return AuthCompletion.Failed(Provider.MyAnimeList, "missing authorization code")
        val verifier = flow.verifier
            ?: return AuthCompletion.Failed(Provider.MyAnimeList, "missing code verifier")

        val response = http.request(
            url = OAuthUrls.MAL_TOKEN,
            method = "POST",
            body = OAuthUrls.malTokenBody(flow.clientId, code, verifier),
            contentType = FORM_CONTENT_TYPE,
        )
        val tokens = tokensFromResponse(response)
            ?: return AuthCompletion.Failed(Provider.MyAnimeList, "token exchange failed")
        val saved = withContext(ioDispatcher) { tokenStore.save(Provider.MyAnimeList, tokens) }
        return if (saved) {
            AuthCompletion.Connected(Provider.MyAnimeList)
        } else {
            AuthCompletion.Failed(Provider.MyAnimeList, "could not store token")
        }
    }

    /**
     * Returns a usable access token, refreshing MyAnimeList tokens when they
     * are expired or close to expiry. Returns null when re-authentication is
     * required. Never logs token values.
     */
    suspend fun accessToken(provider: Provider): String? {
        val tokens = withContext(ioDispatcher) { tokenStore.load(provider) } ?: return null
        if (provider == Provider.AniList) {
            return tokens.accessToken
        }
        val expiresAt = tokens.expiresAtEpochMs
        if (expiresAt != null && clock() < expiresAt - EXPIRY_SKEW_MS) {
            return tokens.accessToken
        }
        return refreshMutex.withLock {
            val latest = withContext(ioDispatcher) { tokenStore.load(provider) } ?: return@withLock null
            val latestExpiry = latest.expiresAtEpochMs
            if (latestExpiry != null && clock() < latestExpiry - EXPIRY_SKEW_MS) {
                return@withLock latest.accessToken
            }
            refreshMal(latest)
        }
    }

    private suspend fun refreshMal(tokens: AuthTokens): String? {
        val refreshToken = tokens.refreshToken ?: return null
        val clientId = clientId(Provider.MyAnimeList)
        if (clientId.isBlank()) return null

        val response = http.request(
            url = OAuthUrls.MAL_TOKEN,
            method = "POST",
            body = OAuthUrls.malRefreshBody(clientId, refreshToken),
            contentType = FORM_CONTENT_TYPE,
        )
        val refreshed = tokensFromResponse(response)
        if (refreshed == null) {
            withContext(ioDispatcher) { tokenStore.clear(Provider.MyAnimeList) }
            return null
        }
        withContext(ioDispatcher) { tokenStore.save(Provider.MyAnimeList, refreshed) }
        return refreshed.accessToken
    }

    private fun tokensFromResponse(response: HttpResponse): AuthTokens? {
        val body = (response as? HttpResponse.Success)?.body as? JsonObject ?: return null
        val accessToken = body.stringOrNull("access_token") ?: return null
        val expiresIn = body.stringOrNull("expires_in")?.toLongOrNull()
        return AuthTokens(
            accessToken = accessToken,
            refreshToken = body.stringOrNull("refresh_token"),
            expiresAtEpochMs = expiresIn?.let { clock() + it * 1000L },
        )
    }

    suspend fun isConnected(provider: Provider): Boolean =
        withContext(ioDispatcher) { tokenStore.load(provider) != null }

    fun userName(provider: Provider): String? = tokenStore.userName(provider)

    suspend fun setUserName(provider: Provider, userName: String) {
        val tokens = withContext(ioDispatcher) { tokenStore.load(provider) } ?: return
        withContext(ioDispatcher) { tokenStore.save(provider, tokens, userName) }
    }

    suspend fun disconnect(provider: Provider) {
        withContext(ioDispatcher) { tokenStore.clear(provider) }
    }

    suspend fun clearInvalidToken(provider: Provider) {
        withContext(ioDispatcher) { tokenStore.clear(provider) }
    }

    private suspend fun clientId(provider: Provider): String = when (provider) {
        Provider.AniList -> preferences.anilistClientId.first()
        Provider.MyAnimeList -> preferences.malClientId.first()
    }

    private fun JsonObject.stringOrNull(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private companion object {
        const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded"
        const val EXPIRY_SKEW_MS = 60_000L
    }
}
