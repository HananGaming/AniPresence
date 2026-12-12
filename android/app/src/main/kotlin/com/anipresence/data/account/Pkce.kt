package com.anipresence.data.account

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * PKCE and OAuth state helpers (RFC 7636).
 *
 * MyAnimeList currently supports only the `plain` challenge method, verified
 * against its authorization reference, so [challenge] returns the verifier for
 * that provider. The S256 variant is kept for providers that support it.
 */
object Pkce {
    private const val VERIFIER_CHARS =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    fun generateVerifier(random: SecureRandom = SecureRandom(), length: Int = 64): String {
        require(length in 43..128) { "PKCE verifier length must be 43..128" }
        return buildString(length) {
            repeat(length) {
                append(VERIFIER_CHARS[random.nextInt(VERIFIER_CHARS.length)])
            }
        }
    }

    fun generateState(random: SecureRandom = SecureRandom()): String =
        buildString(32) {
            repeat(32) {
                append(VERIFIER_CHARS[random.nextInt(VERIFIER_CHARS.length)])
            }
        }

    /** `plain` challenge: the verifier itself (what MAL currently supports). */
    fun challenge(verifier: String): String = verifier

    /** `S256` challenge: base64url(sha256(verifier)) without padding. */
    fun s256Challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
