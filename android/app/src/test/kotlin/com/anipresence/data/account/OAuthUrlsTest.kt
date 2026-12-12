package com.anipresence.data.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthUrlsTest {
    @Test
    fun anilistAuthorizeUrlUsesImplicitGrant() {
        val url = OAuthUrls.anilistAuthorizeUrl("1234")
        assertTrue(url.startsWith("https://anilist.co/api/v2/oauth/authorize?"))
        assertTrue(url.contains("client_id=1234"))
        assertTrue(url.contains("response_type=token"))
    }

    @Test
    fun malAuthorizeUrlIncludesPkcePlain() {
        val url = OAuthUrls.malAuthorizeUrl("cid", "state1", "verifier1")
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("client_id=cid"))
        assertTrue(url.contains("state=state1"))
        assertTrue(url.contains("code_challenge=verifier1"))
        assertTrue(url.contains("code_challenge_method=plain"))
        assertTrue(url.contains("redirect_uri=anipresence%3A%2F%2Foauth%2Fmal"))
    }

    @Test
    fun parsesQueryRedirect() {
        val parsed = OAuthUrls.parseRedirect("anipresence://oauth/mal?code=abc&state=xyz")
        val values = (parsed as OAuthRedirect.Params).values
        assertEquals("abc", values["code"])
        assertEquals("xyz", values["state"])
    }

    @Test
    fun parsesFragmentRedirect() {
        val parsed = OAuthUrls.parseRedirect(
            "anipresence://oauth/anilist#access_token=tok&token_type=Bearer&expires_in=31536000",
        )
        val values = (parsed as OAuthRedirect.Params).values
        assertEquals("tok", values["access_token"])
        assertEquals("31536000", values["expires_in"])
    }

    @Test
    fun decodesPercentEncodedValues() {
        val parsed = OAuthUrls.parseRedirect(
            "anipresence://oauth/mal?code=a%2Fb%2Bc&state=s",
        )
        assertEquals("a/b+c", (parsed as OAuthRedirect.Params).values["code"])
    }

    @Test
    fun identifiesProviderFromRedirect() {
        assertEquals(Provider.AniList, OAuthUrls.providerFromRedirect("anipresence://oauth/anilist#x=1"))
        assertEquals(Provider.MyAnimeList, OAuthUrls.providerFromRedirect("anipresence://oauth/mal?code=1"))
        assertNull(OAuthUrls.providerFromRedirect("anipresence://other/mal"))
        assertNull(OAuthUrls.providerFromRedirect("https://example.com/oauth/mal"))
        assertNull(OAuthUrls.providerFromRedirect("not a uri"))
    }

    @Test
    fun rejectsRedirectWithoutParameters() {
        assertEquals(OAuthRedirect.Invalid, OAuthUrls.parseRedirect("anipresence://oauth/mal"))
        assertEquals(OAuthRedirect.Invalid, OAuthUrls.parseRedirect(":::"))
    }

    @Test
    fun buildsFormBodies() {
        assertEquals(
            "client_id=cid&grant_type=authorization_code&code=code%2F1" +
                "&redirect_uri=anipresence%3A%2F%2Foauth%2Fmal&code_verifier=v",
            OAuthUrls.malTokenBody("cid", "code/1", "v"),
        )
        assertTrue(
            OAuthUrls.malRefreshBody("cid", "refresh").contains("grant_type=refresh_token"),
        )
    }
}
