package com.anipresence.data.account

import com.anipresence.data.anilist.AniListClient
import com.anipresence.data.mal.MalClient
import com.anipresence.data.net.ApiResult

/** Snapshot of one provider connection, for the account screens. */
data class AccountState(
    val provider: Provider,
    val connected: Boolean,
    val userName: String?,
    val profile: AccountProfile?,
)

/**
 * Coordinates OAuth with the provider clients and exposes a small account API
 * to the UI. Tokens stay in [AuthRepository]/[SecureTokenStore].
 */
class AccountRepository(
    private val auth: AuthRepository,
    private val anilist: AniListClient,
    private val mal: MalClient,
) {
    suspend fun state(provider: Provider): AccountState = AccountState(
        provider = provider,
        connected = auth.isConnected(provider),
        userName = auth.userName(provider),
        profile = null,
    )

    suspend fun startAuthorization(provider: Provider): AuthStart =
        auth.authorizationUrl(provider)

    /** Completes the redirect and loads the profile when the token is valid. */
    suspend fun completeAuthorization(uri: String): AuthCompletion {
        val completion = auth.completeAuthorization(uri)
        if (completion is AuthCompletion.Connected) {
            fetchProfile(completion.provider)
        }
        return completion
    }

    suspend fun fetchProfile(provider: Provider): ApiResult<AccountProfile> {
        val token = auth.accessToken(provider) ?: return ApiResult.Unauthorized
        val result = when (provider) {
            Provider.AniList -> anilist.viewer(token)
            Provider.MyAnimeList -> mal.profile(token)
        }
        when (result) {
            is ApiResult.Success -> auth.setUserName(provider, result.value.userName)
            ApiResult.Unauthorized -> auth.clearInvalidToken(provider)
            else -> Unit
        }
        return result
    }

    suspend fun disconnect(provider: Provider) = auth.disconnect(provider)
}
