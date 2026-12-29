package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryReconcileTest {
    private val a = SongRef("content://media/external/audio/media/1", "a.mp3")
    private val b = SongRef("content://media/external/audio/media/2", "b.mp3")
    private val c = SongRef("content://media/external/audio/media/3", "c.mp3")

    private val saved = PersistedState(
        songs = listOf(a, b),
        decisions = mapOf(a.uri to ReviewDecision.KEPT, b.uri to ReviewDecision.REJECTED),
        favorites = setOf(a.uri, b.uri),
        playlists = listOf(UserPlaylist("p", "Mix", listOf(b.uri, a.uri))),
    )

    @Test fun songsMissingFromOneScanKeepTheirUserData() {
        // b is on an unmounted SD card. Its decision, favorite and playlist slot must survive.
        val next = reconcileLibrary(saved, listOf(a, c), null)
        assertEquals(listOf(a, c), next.songs)
        assertEquals(saved.decisions, next.decisions)
        assertEquals(saved.favorites, next.favorites)
        assertEquals(saved.playlists, next.playlists)
    }

    @Test fun newSongsJoinTheReviewQueue() {
        val next = reconcileLibrary(saved, listOf(a, b, c), null)
        assertEquals(listOf(c.uri), next.swipeOrder.drop(next.swipeCursor))
    }

    @Test fun emptyScanOfNonEmptyLibraryIsUnavailable() {
        assertTrue(scanLooksUnavailable(listOf(a), emptyList()))
        assertFalse(scanLooksUnavailable(emptyList(), emptyList()))
        assertFalse(scanLooksUnavailable(listOf(a), listOf(a)))
    }

    @Test fun decisionChangesOnlyTouchWhatChanged() {
        val before = mapOf("x" to ReviewDecision.KEPT, "y" to ReviewDecision.KEPT, "z" to ReviewDecision.KEPT)
        val after = mapOf("x" to ReviewDecision.KEPT, "y" to ReviewDecision.REJECTED, "n" to ReviewDecision.KEPT)
        val delta = decisionChanges(before, after)
        assertEquals(listOf("z"), delta.removed)
        assertEquals(mapOf("y" to ReviewDecision.REJECTED, "n" to ReviewDecision.KEPT), delta.upserted)
    }

    @Test fun strictParseRejectsFilesThatAreNotLibraryState() {
        assertThrows(IllegalArgumentException::class.java) { parsePersistedState("{}", strict = true) }
        assertThrows(Exception::class.java) { parsePersistedState("{\"songs\": [", strict = true) }
        val state = parsePersistedState("""{"songs":[{"uri":"u","fileName":"f.mp3"}],"decisions":{"u":"REJECTED"}}""", strict = true)
        assertEquals(ReviewDecision.REJECTED, state.decisions["u"])
    }
}
