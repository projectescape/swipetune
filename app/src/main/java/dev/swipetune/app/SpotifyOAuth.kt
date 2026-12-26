package dev.swipetune.app

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

internal const val SPOTIFY_REDIRECT = "dev.swipetune.app://spotify/callback"

internal object SpotifyOAuth {
    fun nonce(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

    fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun validCallback(uri: String, expectedState: String, returnedState: String?, started: Long, now: Long): Boolean {
        val parsed = runCatching { URI(uri) }.getOrNull() ?: return false
        return parsed.scheme == "dev.swipetune.app" && parsed.rawAuthority == "spotify" && parsed.rawPath == "/callback" &&
            parsed.rawFragment == null && expectedState.isNotBlank() && returnedState != null &&
            MessageDigest.isEqual(expectedState.toByteArray(), returnedState.toByteArray()) && now - started in 0..600_000
    }
}
