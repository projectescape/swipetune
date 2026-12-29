package dev.swipetune.app

import org.junit.Assert.*
import org.junit.Test

class SpotifyOAuthTest {
    @Test fun pkceMatchesRfc7636Vector() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            SpotifyOAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun verifierHasCorrectLengthAndAlphabet() {
        val first = SpotifyOAuth.nonce()
        assertEquals(43, first.length)
        assertTrue(first.matches(Regex("[A-Za-z0-9_-]+")))
        assertNotEquals(first, SpotifyOAuth.nonce())
    }

    @Test fun callbackRequiresExactRouteMatchingStateAndFreshLogin() {
        assertTrue(SpotifyOAuth.validCallback("$SPOTIFY_REDIRECT?code=sample&state=nonce", "nonce", "nonce", 100, 101))
        val scheme = BuildConfig.APPLICATION_ID
        listOf("https://spotify/callback", "$scheme://spotify/other", "$scheme://spotify:123/callback",
            "$scheme://spotify/callback#fragment", "$scheme://attacker@spotify/callback").forEach {
            assertFalse(SpotifyOAuth.validCallback(it, "nonce", "nonce", 100, 101))
        }
        assertFalse(SpotifyOAuth.validCallback(SPOTIFY_REDIRECT, "nonce", "different", 100, 101))
        assertFalse(SpotifyOAuth.validCallback(SPOTIFY_REDIRECT, "", "", 100, 101))
        assertFalse(SpotifyOAuth.validCallback(SPOTIFY_REDIRECT, "nonce", null, 100, 101))
        assertFalse(SpotifyOAuth.validCallback(SPOTIFY_REDIRECT, "nonce", "nonce", 100, 700_101))
        assertFalse(SpotifyOAuth.validCallback(SPOTIFY_REDIRECT, "nonce", "nonce", 100, 99))
    }

    @Test fun redirectFollowsTheInstalledApplicationId() {
        assertEquals("${BuildConfig.APPLICATION_ID}://spotify/callback", SPOTIFY_REDIRECT)
    }

    @Test fun debugAndReleaseCallbacksAreNotInterchangeable() {
        val release = "dev.swipetune.app://spotify/callback"
        val debug = "dev.swipetune.app.debug://spotify/callback"
        assertTrue(SpotifyOAuth.validCallback("$release?code=c&state=n", "n", "n", 100, 101, redirect = release))
        assertTrue(SpotifyOAuth.validCallback("$debug?code=c&state=n", "n", "n", 100, 101, redirect = debug))
        assertFalse(SpotifyOAuth.validCallback("$release?code=c&state=n", "n", "n", 100, 101, redirect = debug))
        assertFalse(SpotifyOAuth.validCallback("$debug?code=c&state=n", "n", "n", 100, 101, redirect = release))
    }
}
