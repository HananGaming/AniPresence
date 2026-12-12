package com.anipresence.data.account

/** Supported tracking providers. [id] is the stable storage/API key. */
enum class Provider(val id: String) {
    AniList("anilist"),
    MyAnimeList("mal"),
    ;

    companion object {
        fun fromId(id: String): Provider? = entries.firstOrNull { it.id == id }
    }
}

/** Tokens as stored by the provider flow. Never log these values. */
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtEpochMs: Long? = null,
)

/** Non-secret information about the connected account. */
data class AccountProfile(
    val provider: Provider,
    val userId: Long?,
    val userName: String,
    val avatarUrl: String?,
)
