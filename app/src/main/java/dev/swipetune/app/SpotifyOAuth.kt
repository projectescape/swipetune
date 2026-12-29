package dev.swipetune.app

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

// Set per build type in app/build.gradle.kts so debug and release logins can't reach each other.
internal const val SPOTIFY_REDIRECT = BuildConfig.SPOTIFY_REDIRECT

internal object SpotifyOAuth {
    fun nonce(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

    fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun validCallback(uri: String, expectedState: String, returnedState: String?, started: Long, now: Long,
                      redirect: String = SPOTIFY_REDIRECT): Boolean {
        val parsed = runCatching { URI(uri) }.getOrNull() ?: return false
        val expected = URI(redirect)
        return parsed.scheme == expected.scheme && parsed.rawAuthority == expected.rawAuthority && parsed.rawPath == expected.rawPath &&
            parsed.rawFragment == null && expectedState.isNotBlank() && returnedState != null &&
            MessageDigest.isEqual(expectedState.toByteArray(), returnedState.toByteArray()) && now - started in 0..600_000
    }
}
