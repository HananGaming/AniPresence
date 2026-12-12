package com.anipresence.data.account

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    @Test
    fun verifierHasRequiredLengthAndCharset() {
        val verifier = Pkce.generateVerifier(SecureRandom())
        assertTrue(verifier.length in 43..128)
        assertTrue(verifier.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test
    fun verifiersAndStatesAreUnique() {
        assertNotEquals(Pkce.generateVerifier(), Pkce.generateVerifier())
        assertNotEquals(Pkce.generateState(), Pkce.generateState())
    }

    @Test
    fun plainChallengeIsTheVerifier() {
        val verifier = "abc123"
        assertEquals(verifier, Pkce.challenge(verifier))
    }

    @Test
    fun s256MatchesRfc7636Example() {
        // RFC 7636 appendix B.
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.s256Challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }
}
