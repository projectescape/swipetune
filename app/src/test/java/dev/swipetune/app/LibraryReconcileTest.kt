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

    private fun rejected(state: PersistedState) = state.songs.filter { state.decisions[it.uri] == ReviewDecision.REJECTED }

    @Test fun absentRejectedSongKeepsItsDetailsAndIsCheckedAfterRestore() {
        // Database A: reject track 2, then scan while only track 1 is available.
        val one = song(1, "one.mp3"); val two = song(2, "two.mp3")
        val onA = PersistedState(songs = listOf(one, two), decisions = mapOf(two.uri to ReviewDecision.REJECTED), mediaStoreVersion = "A")
        val absent = reconcileLibrary(onA, listOf(one), null, "A")
        assertEquals(ReviewDecision.REJECTED, absent.decisions[two.uri])
        assertEquals(listOf(two), absent.missingSongs)
        val reloaded = parsePersistedState(encodePersistedState(absent))
        assertEquals(listOf(two), reloaded.missingSongs)
        // Restore onto database B, where id 2 is an unrelated song.
        val unrelated = song(2, "unrelated.mp3")
        val onB = reconcileLibrary(reloaded, listOf(one, unrelated), null, "B")
        assertTrue(onB.decisions.isEmpty())
        assertTrue(rejected(onB).isEmpty())
    }

    @Test fun rejectionWithoutDetailsIsNeverAppliedAfterADatabaseChange() {
        // Saved by a build that dropped details of absent songs: nothing describes id 2.
        val one = song(1, "one.mp3")
        val saved = PersistedState(
            songs = listOf(one),
            decisions = mapOf("content://media/external/audio/media/2" to ReviewDecision.REJECTED),
            favorites = setOf("content://media/external/audio/media/2"),
            mediaStoreVersion = "A",
        )
        val scan = listOf(one, song(2, "unrelated.mp3"))
        val known = reconcileLibrary(saved, scan, null, "B")
        assertTrue(known.decisions.isEmpty())
        assertTrue(known.favorites.isEmpty())
        // Unknown saved version (upgrade): 1 of 1 IDs match, so the favorite may stay, the rejection may not.
        val upgrade = reconcileLibrary(saved.copy(mediaStoreVersion = null), scan, null, "B")
        assertTrue(upgrade.decisions.isEmpty())
        assertEquals(saved.favorites, upgrade.favorites)
        assertTrue(rejected(upgrade).isEmpty())
    }

    @Test fun absentSongReturningAsAnotherFileLosesItsRejection() {
        val one = song(1, "one.mp3"); val two = song(2, "two.mp3")
        val saved = PersistedState(songs = listOf(one), missingSongs = listOf(two),
            decisions = mapOf(two.uri to ReviewDecision.REJECTED), mediaStoreVersion = "A")
        val next = reconcileLibrary(saved, listOf(one, song(2, "other.mp3")), null, "A")
        assertTrue(next.decisions.isEmpty())
        assertTrue(next.missingSongs.isEmpty())
        val back = reconcileLibrary(saved, listOf(one, two), null, "A")
        assertEquals(listOf(two), rejected(back))
    }

    private fun tagged(id: Int, file: String, title: String, artist: String, ms: Long = 180_000) =
        song(id, file, title = title, ms = ms).copy(artist = artist)

    @Test fun fileNameMatchWithAnotherArtistLosesToTheRenamedOriginal() {
        // Rejected 01.mp3 by A was renamed with unchanged tags. Another 01.mp3 by B is present.
        val original = tagged(1, "01.mp3", "Song", "Artist A")
        val saved = PersistedState(songs = listOf(original), decisions = mapOf(original.uri to ReviewDecision.REJECTED), mediaStoreVersion = "a")
        val renamed = tagged(5, "Artist A - Song.mp3", "Song", "Artist A")
        val other = tagged(6, "01.mp3", "Song", "Artist B")
        val next = reconcileLibrary(saved, listOf(other, renamed), null, "b")
        assertEquals(mapOf(renamed.uri to ReviewDecision.REJECTED), next.decisions)
    }

    @Test fun fileNameMatchWithConflictingTagsAndUnknownLengthIsNotApplied() {
        val original = tagged(1, "01.mp3", "Song A", "Artist A", ms = 0)
        val saved = PersistedState(songs = listOf(original), decisions = mapOf(original.uri to ReviewDecision.REJECTED), mediaStoreVersion = "a")
        val other = tagged(6, "01.mp3", "Song B", "Artist B")
        assertTrue(reconcileLibrary(saved, listOf(other), null, "b").decisions.isEmpty())
        // The same URI holding a same-named file with other tags isn't the same file either.
        val sameUri = tagged(1, "01.mp3", "Song B", "Artist B")
        assertTrue(reconcileLibrary(saved, listOf(sameUri), null, "b").decisions.isEmpty())
    }

    @Test fun fileNameAndTagCandidatesThatDisagreeAreAmbiguous() {
        val original = tagged(1, "01.mp3", "Song", "Artist A")
        val saved = PersistedState(songs = listOf(original), decisions = mapOf(original.uri to ReviewDecision.REJECTED), mediaStoreVersion = "a")
        val untagged = song(6, "01.mp3", title = "Song", ms = 180_000)
        val renamed = tagged(5, "Song.mp3", "Song", "Artist A")
        assertTrue(reconcileLibrary(saved, listOf(untagged, renamed), null, "b").decisions.isEmpty())
    }

    @Test fun listeningHistoryFollowsVerifiedMatchesAcrossChains() {
        // Old phone: 19 = a.mp3, 20 = b.mp3, 30 = c.mp3. New phone: 20 = a.mp3, 21 = b.mp3, 30 = unrelated.
        val a = song(19, "a.mp3"); val b = song(20, "b.mp3"); val c = song(30, "c.mp3")
        val saved = PersistedState(songs = listOf(a, b, c), favorites = setOf(a.uri), mediaStoreVersion = "old")
        val scan = listOf(song(20, "a.mp3"), song(21, "b.mp3"), song(30, "unrelated.mp3"))
        fun event(uri: String, at: Long) = PlayEventEntity(id = at, trackUri = uri, startedAtMs = at, listenedMs = 1, completed = true, skipped = false, source = "local")
        val events = listOf(event(a.uri, 1), event(b.uri, 2), event(c.uri, 3), event("content://media/external/audio/media/99", 4))
        val moved = remapPlayEvents(events, remapMapping(saved, scan))
        assertEquals(
            listOf(event("content://media/external/audio/media/20", 1), event("content://media/external/audio/media/21", 2)),
            moved,
        )
        assertEquals(setOf("content://media/external/audio/media/20"), reconcileLibrary(saved, scan, null, "new").favorites)
    }

    @Test fun listeningHistoryKeepsUncheckableSongsOnlyWhileIdsHold() {
        val a = song(1, "a.mp3")
        val saved = PersistedState(songs = listOf(a))
        val event = PlayEventEntity(trackUri = "content://media/external/audio/media/9", startedAtMs = 1, listenedMs = 1, completed = true, skipped = false, source = "local")
        assertEquals(listOf(event), remapPlayEvents(listOf(event), remapMapping(saved, listOf(a))))
        assertTrue(remapPlayEvents(listOf(event), remapMapping(saved.copy(mediaStoreVersion = "x"), listOf(a))).isEmpty())
    }

    @Test fun fileNameAloneNeverCarriesARejectionAcrossDatabases() {
        // Rejected A/01.mp3 with no artist and no length. Only B/01.mp3 shares the generic name.
        val original = SongRef("content://media/external/audio/media/1", "01.mp3", folderName = "A")
        val saved = PersistedState(songs = listOf(original), decisions = mapOf(original.uri to ReviewDecision.REJECTED),
            favorites = setOf(original.uri), mediaStoreVersion = "a")
        for (id in listOf(5, 1)) { // a different URI, then the recycled URI
            val other = SongRef("content://media/external/audio/media/$id", "01.mp3", folderName = "B", durationMs = 241_000)
            val next = reconcileLibrary(saved, listOf(other), null, "b")
            assertTrue("id $id", next.decisions.isEmpty())
            assertTrue("id $id", rejected(next).isEmpty())
            assertEquals("id $id: stays pending review", listOf(other.uri), next.swipeOrder.drop(next.swipeCursor))
        }
        // Unknown saved version: when the IDs demonstrably still hold, a song on its own ID keeps its rejection.
        val upgrade = reconcileLibrary(saved.copy(mediaStoreVersion = null), listOf(original), null, null)
        assertEquals(listOf(original), rejected(upgrade))
    }

    @Test fun fileNameMatchWithIndependentEvidenceCarriesARejection() {
        val bare = SongRef("content://media/external/audio/media/1", "01.mp3")
        fun carried(saved: SongRef, scanned: SongRef) = reconcileLibrary(
            PersistedState(songs = listOf(saved), decisions = mapOf(saved.uri to ReviewDecision.REJECTED), mediaStoreVersion = "a"),
            listOf(scanned), null, "b",
        ).decisions[scanned.uri] == ReviewDecision.REJECTED
        val moved = bare.copy(uri = "content://media/external/audio/media/5")
        assertTrue(carried(bare.copy(artist = "Artist"), moved.copy(artist = "Artist")))
        assertTrue(carried(bare.copy(album = "Album"), moved.copy(album = "Album")))
        assertTrue(carried(bare.copy(durationMs = 241_000), moved.copy(durationMs = 240_500)))
        assertTrue(carried(bare.copy(durationMs = 241_000), bare.copy(durationMs = 241_000)))
        assertFalse(carried(bare.copy(album = "Album"), moved))
    }

    @Test fun remappedPlaylistsKeepOrderAndRepeats() {
        val one = song(1, "one.mp3"); val two = song(2, "two.mp3")
        val saved = PersistedState(songs = listOf(one, two),
            playlists = listOf(UserPlaylist("p", "Mix", listOf(one.uri, two.uri, one.uri)), UserPlaylist("q", "Twice", listOf(one.uri, one.uri))),
            mediaStoreVersion = "a")
        val next = reconcileLibrary(saved, listOf(song(7, "one.mp3"), song(8, "two.mp3")), null, "b")
        val m = "content://media/external/audio/media/"
        assertEquals(listOf("${m}7", "${m}8", "${m}7"), next.playlists[0].songUris)
        assertEquals(listOf("${m}7", "${m}7"), next.playlists[1].songUris)
    }
}
