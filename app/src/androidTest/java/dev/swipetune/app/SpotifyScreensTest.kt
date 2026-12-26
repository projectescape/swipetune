package dev.swipetune.app

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test

/** Fixtures are confined to instrumentation; no test accounts or playlists ship. */
@OptIn(ExperimentalTestApi::class)
class SpotifyScreensTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val playlists = listOf(SpotifyPlaylist("rock", "Rock"), SpotifyPlaylist("hindi", "Hindi Rock"))
    private val song = SpotifyTrack("spotify:track:fixture", "A song with a long title for layout testing", "An artist with a long display name", "Album")

    private fun render(page: String, width: Int, dark: Boolean = false, connected: Boolean = true, height: Int = 900,
        withMatches: Boolean = false, confirmed: Boolean = false, emptyLater: Boolean = false) {
        val vm = SpotifyViewModel(app)
        val session = SpotifySession("fixture", SPOTIFY_LIKED, "Liked Songs", playlists, listOf(song))
        val state = SpotifyUiState(connected = connected, accountId = "fixture", accountName = "Test account", playlists = playlists, session = session)
        val local = SongRef("local", "file.mp3", title = "Original", album = "Studio", durationMs = 181000)
        val fixture = when {
            confirmed -> state.copy(accepted = listOf(local, local.copy(uri = "other", title = "Next song")),
                confirmed = SpotifyMatches().withMatch(local.uri, song))
            emptyLater -> state
            withMatches -> state.copy(accepted = listOf(local), matchSong = local,
                matches = listOf(song.copy(album = "Live", durationMs = 243000)), liked = setOf(song.uri))
            page == "later" -> state.copy(session = session.copy(later = listOf(SpotifyDraft(song, listOf("hindi"), "Test source"))))
            else -> state
        }
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, height.dp))) {
                ExpressiveSwipeTuneTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, false) {
                    SpotifyScreen(fixture, vm, {}, initialPage = page)
                }
            }
        }
        compose.waitForIdle()
        val output = app.cacheDir.resolve("spotify-$page-$width-${if (dark) "dark" else "light"}.png")
        output.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun connect320() { render("home", 320, connected = false); compose.onNodeWithText("Connect Spotify").assertExists() }
    @Test fun confirmedSongsLeadToDestinationsWithoutLosingProgress() {
        render("export", 375, confirmed = true)
        compose.onNodeWithText("Continue matching · 1 left").assertIsDisplayed()
        compose.onNodeWithText("Sort matched songs · 1").performClick()
        compose.onNodeWithText("From Matched songs").assertIsDisplayed()
        compose.onNodeWithText("Rock").performClick()
        compose.onNodeWithText("Start sorting · 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Sort matched songs · 1").assertIsDisplayed()
    }

    @Test fun emptyLaterReturnsToSorting() {
        render("later", 375, emptyLater = true)
        compose.onNodeWithText("Resume sorting").performClick()
        compose.onNodeWithText("Quick picks").assertIsDisplayed()
    }
    @Test fun resumeAndCancelDisconnect320() {
        render("home", 320, dark = true)
        compose.onNodeWithText(song.title).assertIsDisplayed()
        compose.onNodeWithText("Resume sorting").assertIsDisplayed()
        compose.onNodeWithContentDescription("Spotify account options").performClick()
        compose.onNodeWithText("Disconnect Spotify").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Disconnect Spotify?").assertDoesNotExist()
        compose.onNodeWithText("Resume sorting").performClick()
        compose.onNodeWithText("Quick picks").assertIsDisplayed()
    }
    @Test fun sources375() {
        render("source", 375)
        compose.onNodeWithText("All your saved Spotify songs").assertIsDisplayed()
        compose.onNodeWithText("Find a playlist").performTextInput("hindi")
        compose.onNodeWithText("Hindi Rock").performClick()
        compose.onNodeWithText("Choose destinations").performClick()
        compose.onNodeWithText("From Hindi Rock").assertIsDisplayed()
        compose.onNodeWithText("Rock").performClick()
        compose.onNodeWithText("Start sorting · 1").assertIsDisplayed()
    }
    @Test fun destinations414() { render("destinations", 414); compose.onNodeWithText("New playlist").assertExists() }
    @Test fun sorter320() {
        render("sort", 320)
        compose.onNodeWithText("Choose").performClick()
        compose.onNodeWithText("Playlists for this song").assertExists()
        compose.onNodeWithText("Done · 0 selected").performClick()
        compose.onNodeWithText("Rock").performClick()
        compose.onNodeWithText("Hindi Rock").performClick()
        compose.onNodeWithText("Add to 2").assertExists()
        compose.onNodeWithText("Rock").assertIsSelected()
    }
    @Test fun sorter375Dark() { render("sort", 375, dark = true); compose.onNodeWithText("Hindi Rock").assertExists() }
    @Test fun sorter414() { render("sort", 414); compose.onNodeWithText("Rock").assertExists() }
    @Test fun sorter768Dark() {
        render("sort", 768, dark = true)
        compose.onNodeWithText("Undo last swipe").assertExists()
    }
    @Test fun emptyExport320() { render("export", 320); compose.onNodeWithText("No accepted local songs yet. Keep songs in local Review, then return here.").assertExists() }

    @Test fun filterLaterByPlaylist() {
        render("later", 375)
        compose.onNodeWithText("Find songs, artists or playlists").performTextInput("Hindi")
        compose.onNodeWithText(song.title).assertIsDisplayed()
        compose.onNodeWithText("Hindi").performTextInput("pop")
        compose.onNodeWithText("No matching songs").assertIsDisplayed()
    }

    @Test fun confirmExistingMatch320() {
        render("export", 320, withMatches = true)
        compose.onNodeWithText("Studio · 3:01").assertExists()
        compose.onNodeWithText("Live · 4:03").assertExists()
        compose.onNodeWithText("Already liked").assertExists()
        compose.onNodeWithText("Confirm match").assertExists()
        compose.onNodeWithText("Song details").assertIsDisplayed()
        compose.onNodeWithText("Edit search").performClick()
        compose.onNodeWithText("Spotify search").assertExists()
        compose.onNodeWithText("Close search").performClick()
        compose.onNodeWithText("Confirm match").assertExists()
    }

    @Test fun sorterLandscape() {
        render("sort", 720, height = 348)
        compose.onNodeWithText(song.title).assertIsDisplayed()
        compose.onNodeWithText("Rock").assertIsDisplayed()
    }
}
