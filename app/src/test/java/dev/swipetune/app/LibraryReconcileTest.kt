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

class BackupRemapTest {
    private fun song(id: Int, file: String, title: String = file.substringBefore('.'), ms: Long = 200_000) =
        SongRef("content://media/external/audio/media/$id", file, title = title, durationMs = ms)

    @Test fun anotherDevicesIdsAreMatchedByFileNotById() {
        // On the old phone id 1 was "keep.mp3" and id 2 was "reject.mp3".
        val keep = song(1, "keep.mp3")
        val reject = song(2, "reject.mp3")
        val saved = PersistedState(
            songs = listOf(keep, reject),
            decisions = mapOf(reject.uri to ReviewDecision.REJECTED),
            favorites = setOf(keep.uri),
            mediaStoreVersion = "old-phone",
        )
        // On the new phone the same ids belong to other files.
        val scan = listOf(song(1, "reject.mp3"), song(2, "unrelated.mp3"), song(7, "keep.mp3"))
        val next = reconcileLibrary(saved, scan, null, "new-phone")
        assertEquals(mapOf("content://media/external/audio/media/1" to ReviewDecision.REJECTED), next.decisions)
        assertEquals(setOf("content://media/external/audio/media/7"), next.favorites)
        assertEquals("new-phone", next.mediaStoreVersion)
    }

    @Test fun unmatchedSongsAreDroppedWhenIdsCannotBeTrusted() {
        val gone = song(3, "gone.mp3")
        val saved = PersistedState(songs = listOf(gone), decisions = mapOf(gone.uri to ReviewDecision.REJECTED), mediaStoreVersion = "a")
        val next = reconcileLibrary(saved, listOf(song(3, "someone-else.mp3")), null, "b")
        assertTrue(next.decisions.isEmpty())
    }

    @Test fun ambiguousMatchesAreDropped() {
        val saved = PersistedState(
            songs = listOf(song(1, "intro.mp3")),
            favorites = setOf(song(1, "intro.mp3").uri),
            mediaStoreVersion = "a",
        )
        val next = reconcileLibrary(saved, listOf(song(5, "intro.mp3"), song(6, "Intro.mp3")), null, "b")
        assertTrue(next.favorites.isEmpty())
    }

    @Test fun upgradeOnSameDeviceKeepsAbsentSongs() {
        // No version saved yet (first launch after upgrade). IDs still describe the same files.
        val a = song(1, "a.mp3"); val b = song(2, "b.mp3"); val onSdCard = song(3, "c.mp3")
        val saved = PersistedState(songs = listOf(a, b, onSdCard), favorites = setOf(a.uri, onSdCard.uri))
        val next = reconcileLibrary(saved, listOf(a, b), null, "v1")
        assertEquals(setOf(a.uri, onSdCard.uri), next.favorites)
    }

    @Test fun sameDatabaseIsTrustedWithoutChecks() {
        val a = song(1, "a.mp3")
        val saved = PersistedState(songs = listOf(a), favorites = setOf(a.uri, "content://elsewhere/9"), mediaStoreVersion = "v1")
        val next = reconcileLibrary(saved, listOf(a), null, "v1")
        assertEquals(saved.favorites, next.favorites)
    }

    @Test fun editedTagsStillMatchByOriginalTags() {
        val edited = song(1, "track01.mp3", title = "Edited").copy(
            edit = SongEdit("s", "Real Title", "Artist", "Album", 1, 1, null, null),
            artist = "Edited artist",
        )
        val saved = PersistedState(songs = listOf(edited), favorites = setOf(edited.uri), mediaStoreVersion = "a")
        val scanned = song(9, "01 Real Title.mp3", title = "Real Title").copy(artist = "Artist")
        val next = reconcileLibrary(saved, listOf(scanned), null, "b")
        assertEquals(setOf(scanned.uri), next.favorites)
    }
}
