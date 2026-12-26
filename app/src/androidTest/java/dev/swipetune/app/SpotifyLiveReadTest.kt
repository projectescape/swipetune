package dev.swipetune.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run explicitly against a signed-in preview with -e spotifyLiveRead true. No library writes. */
class SpotifyLiveReadTest {
    @Test fun membershipCheckAgreesWithPlaylistCards() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("spotifyLiveRead") == "true")
        val app = ApplicationProvider.getApplicationContext<Application>()
        val api = SpotifyApi(ServiceCredentials(app, "spotify"))
        runBlocking {
            val owner = api.profile().user
            val playlist = api.playlists(owner).first { it.owned }
            val cards = api.tracks(playlist.id) { _, _ -> }
            val membership = api.playlist(playlist.id)
            assertTrue("Expected at least one song to compare", cards.isNotEmpty())
            assertEquals(cards.map { it.uri }, membership.uris.filter { it.startsWith("spotify:track:") }.distinct())
            assertEquals(membership, api.playlist(playlist.id))
        }
    }
}
