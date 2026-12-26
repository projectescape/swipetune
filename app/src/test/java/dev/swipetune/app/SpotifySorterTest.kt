package dev.swipetune.app

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SpotifySorterTest {
    @Test fun resumingMatchedSongsDropsRejectedAndIncludesNewlyConfirmedTracks() {
        val replacement = track.copy(uri = "spotify:track:two")
        val confirmed = SpotifyMatches().withMatch("one", track).withMatch("two", replacement)
        val old = session().copy(sourceId = SPOTIFY_MATCHED)
        val accepted = listOf(SongRef("two", "two.mp3"))
        val updated = old.syncAccepted(confirmed, accepted)
        assertEquals(listOf(replacement), updated.tracks)
        assertSame(updated, updated.syncAccepted(confirmed, accepted))
        val interrupted = old.copy(pending = SpotifyPending(SpotifyDecision(track.uri, listOf("rock"), false, emptyList())))
        assertSame(interrupted, interrupted.syncAccepted(confirmed, accepted))
        val remote = session()
        assertSame(remote, remote.syncAccepted(confirmed, accepted))
        assertEquals(1, old.copy(cursor = 1).syncAccepted(confirmed, accepted).cursor)
    }

    @Test fun previousMatchesDoNotInventLinksAndNewOnesRoundTrip() {
        val old = SpotifySessionJson.decodeMatches("""["one","two"]""")
        assertEquals(setOf("one", "two"), old.recordings.keys)
        val accepted = listOf(SongRef("one", "one.mp3"), SongRef("two", "two.mp3"))
        assertTrue(old.tracksFor(accepted).isEmpty())
        val confirmed = old.withMatch("two", track)
        val stored = SpotifySessionJson.decodeMatches(SpotifySessionJson.encodeMatches(confirmed))
        assertEquals(confirmed, stored)
        assertEquals(listOf(track), stored.tracksFor(accepted))
        assertTrue(stored.tracksFor(accepted.take(1)).isEmpty())
        assertEquals(listOf(track), stored.withMatch("one", track).tracksFor(accepted))
    }

    @Test fun sortingConfirmedSongsKeepsTheOriginalSessionAndNeverRemovesSource() = runTest {
        val api = Fake()
        val old = session()
        val active = old.switchTo(session(remove = true).copy(sourceId = SPOTIFY_MATCHED))
        assertEquals(old.deck, active.paused.single().deck)
        val sorter = SpotifySorter(api) {}
        sorter.decide(active, setOf("rock", "hindi"), false)
        assertEquals(2, api.posts)
        assertEquals(listOf(track.uri), api.entries["rock"])
        assertEquals(listOf(track.uri), api.entries["hindi"])
        assertTrue(active.last!!.mutations.all { it.add })
    }

    private val track = SpotifyTrack("spotify:track:one", "One", "Artist")
    private fun session(remove: Boolean = false) = SpotifySession("account", "source", "Filter later",
        listOf(SpotifyPlaylist("rock", "Rock"), SpotifyPlaylist("hindi", "Hindi Rock")), listOf(track), remove)

    @Test fun refreshPreservesReviewedPrefixAndNextCardWhileUpdatingRemainingSongs() {
        val next = track.copy(uri = "spotify:track:two")
        val gone = track.copy(uri = "spotify:track:three")
        val fresh = track.copy(uri = "spotify:track:four")
        val s = session().copy(tracks = listOf(track, next, gone), cursor = 1)
        val updated = s.refreshed(listOf(fresh, next, track, next))
        assertEquals(next, updated.current)
        assertEquals(listOf(track, next, fresh), updated.tracks)
        assertNotEquals(s.deck, updated.deck)
        assertEquals(listOf(track), updated.refreshed(emptyList()).tracks)
    }

    @Test fun laterRemembersPicksAndPromotionDoesNotMoveTheOriginal() = runTest {
        val api = Fake()
        val sorter = SpotifySorter(api) {}
        val targets = linkedSetOf("rock", "hindi")
        val s = session(remove = true)
        sorter.decide(s, targets, defer = true)
        assertEquals(0, api.posts)
        val reopened = SpotifySessionJson.decode(SpotifySessionJson.encode(s))
        assertEquals(targets.toList(), reopened.later.single().candidates)
        sorter.decide(reopened, targets, defer = false, laterUri = track.uri)
        assertEquals(2, api.posts)
        assertEquals(listOf(track.uri), api.entries["source"])
        assertTrue(reopened.later.isEmpty())
        val again = SpotifySessionJson.decode(SpotifySessionJson.encode(reopened))
        sorter.undo(again)
        assertEquals(s.later, again.later)
        assertEquals(1, again.cursor)
        assertTrue(api.entries.getValue("rock").isEmpty())
        assertTrue(api.entries.getValue("hindi").isEmpty())
    }

    @Test fun changingPicksAndDismissingOnlyAffectLocalDraft() = runTest {
        val api = Fake()
        val sorter = SpotifySorter(api) {}
        val s = session(remove = true)
        sorter.decide(s, setOf("rock"), true)
        sorter.decide(s, setOf("hindi"), true, track.uri)
        assertEquals(listOf("hindi"), s.later.single().candidates)
        sorter.undo(s)
        assertEquals(listOf("rock"), s.later.single().candidates)
        sorter.decide(s, emptySet(), false, track.uri, skip = true)
        assertTrue(s.later.isEmpty())
        sorter.undo(s)
        assertEquals(track, s.later.single().track)
        assertEquals(0, api.posts)
        assertEquals(listOf(track.uri), api.entries["source"])
    }

    @Test fun switchingCollectionsPreservesPositionAndLaterAcrossRestarts() = runTest {
        val sorter = SpotifySorter(Fake()) {}
        val s = session().copy(tracks = listOf(track, track.copy(uri = "spotify:track:two")))
        sorter.decide(s, setOf("rock"), true)
        val next = s.switchTo(session().copy(sourceId = SPOTIFY_LIKED))
        val saved = SpotifySessionJson.encode(next, includeTracks = false)
        val reloaded = SpotifySessionJson.decode(saved) { id -> check(id == next.deck); next.tracks }
        assertEquals(s.bookmark(), reloaded.paused.single())
        assertEquals(s.later, reloaded.later)
        sorter.decide(reloaded, emptySet(), false, skip = true)
        assertEquals(s.later, reloaded.later)
        assertTrue(runCatching { reloaded.switchTo(session().copy(accountId = "different")) }.isFailure)
    }

    @Test fun removedDestinationOnRetryPreventsLossOfOriginal() = runTest {
        val api = Fake()
        val sorter = SpotifySorter(api) {}
        val s = session(remove = true)
        api.failOn = "hindi"
        assertTrue(runCatching { sorter.decide(s, linkedSetOf("rock", "hindi"), false) }.isFailure)
        api.entries.getValue("rock").clear()
        api.failOn = null
        assertTrue(runCatching { sorter.resume(s) }.isFailure)
        assertEquals(listOf(track.uri), api.entries["source"])
        sorter.keepSource(s)
        assertNull(s.pending)
    }

    @Test fun stoppingAfterPartialAddAllowsNewSelectionWithoutRepeatingWrites() = runTest {
        val api = Fake()
        val sorter = SpotifySorter(api) {}
        val s = session(remove = true)
        api.failOn = "hindi"
        assertTrue(runCatching { sorter.decide(s, linkedSetOf("rock", "hindi"), false) }.isFailure)
        sorter.stopAdding(s)
        assertEquals(track, s.current)
        assertNull(s.pending)
        assertEquals(listOf(track.uri), api.entries["source"])
        assertEquals(listOf(track.uri), api.entries["rock"])
        sorter.decide(s, emptySet(), false, skip = true)
        assertEquals(1, api.posts)
    }

    private class Fake : SpotifyGateway {
        val entries = mutableMapOf("source" to mutableListOf("spotify:track:one"), "rock" to mutableListOf<String>(), "hindi" to mutableListOf<String>())
        val revisions = mutableMapOf<String, Int>()
        var failOn: String? = null
        var timeoutAfterAdd = false
        var posts = 0
        override suspend fun playlist(id: String) = SpotifyPlaylistContents((revisions[id] ?: 0).toString(), entries.getValue(id).toList())
        override suspend fun add(id: String, uri: String, position: Int?): String {
            if (id == failOn) error("Network unavailable")
            posts++
            entries.getValue(id).add(position ?: entries.getValue(id).size, uri)
            revisions[id] = (revisions[id] ?: 0) + 1
            if (timeoutAfterAdd) { timeoutAfterAdd = false; error("Timed out after send") }
            return revisions.getValue(id).toString()
        }
        override suspend fun remove(id: String, uri: String, snapshot: String): String {
            entries.getValue(id).removeAll { it == uri }
            revisions[id] = (revisions[id] ?: 0) + 1
            return revisions.getValue(id).toString()
        }
    }

    @Test fun addsToMultiplePlaylistsPreservingSource() = runTest {
        val api = Fake(); val s = session()
        SpotifySorter(api) {}.decide(s, setOf("rock", "hindi"), false)
        assertEquals(listOf(track.uri), api.entries["rock"])
        assertEquals(listOf(track.uri), api.entries["hindi"])
        assertEquals(listOf(track.uri), api.entries["source"])
        assertEquals(1, s.cursor)
    }

    @Test fun undoPreservesPreexistingDestinationMembership() = runTest {
        val api = Fake(); val s = session()
        api.entries.getValue("rock").add(track.uri)
        val sorter = SpotifySorter(api) {}
        sorter.decide(s, setOf("rock", "hindi"), false)
        sorter.undo(s)
        assertEquals(listOf(track.uri), api.entries["rock"])
        assertTrue(api.entries.getValue("hindi").isEmpty())
        assertEquals(0, s.cursor)
    }

    @Test fun partialFailureSurvivesSerializationAndDoesNotRepeatSuccessfulWrites() = runTest {
        val api = Fake(); var disk = ""; val s = session(remove = true)
        val sorter = SpotifySorter(api) { disk = SpotifySessionJson.encode(it) }
        api.failOn = "hindi"
        assertTrue(runCatching { sorter.decide(s, linkedSetOf("rock", "hindi"), false) }.isFailure)
        assertEquals(listOf(track.uri), api.entries["source"])
        val reopened = SpotifySessionJson.decode(disk)
        assertEquals(0, reopened.cursor)
        assertNotNull(reopened.pending)
        api.failOn = null
        SpotifySorter(api) {}.resume(reopened)
        assertEquals(2, api.posts)
        assertTrue(api.entries.getValue("source").isEmpty())
        assertEquals(1, reopened.cursor)
    }

    @Test fun timeoutAfterCommitChecksMembershipAndPreservesAmbiguousWriteOnUndo() = runTest {
        val api = Fake(); val s = session(); var disk = ""
        val sorter = SpotifySorter(api) { disk = SpotifySessionJson.encode(it) }
        api.timeoutAfterAdd = true
        assertTrue(runCatching { sorter.decide(s, setOf("rock"), false) }.isFailure)
        val reopened = SpotifySessionJson.decode(disk)
        val next = SpotifySorter(api) {}
        next.resume(reopened)
        assertEquals(1, api.posts)
        assertNotNull(reopened.note)
        next.undo(reopened)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }

    @Test fun undoRefusesToRemoveSongsAfterExternalPlaylistChange() = runTest {
        val api = Fake(); val s = session(); val sorter = SpotifySorter(api) {}
        sorter.decide(s, setOf("rock"), false)
        api.revisions["rock"] = 50
        assertTrue(runCatching { sorter.undo(s) }.isFailure)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }

    @Test fun sourceRemovalOccursAfterAddsAndUndoRestoresOriginalPosition() = runTest {
        val api = Fake(); val s = session(remove = true); val sorter = SpotifySorter(api) {}
        api.entries.getValue("source").add(0, "spotify:track:before")
        sorter.decide(s, setOf("rock"), false)
        assertEquals(listOf("spotify:track:before"), api.entries["source"])
        sorter.undo(s)
        assertEquals(listOf("spotify:track:before", track.uri), api.entries["source"])
        assertTrue(api.entries.getValue("rock").isEmpty())
    }

    @Test fun deferAndUndoMakeNoRemoteWrites() = runTest {
        val api = Fake(); val s = session(); val sorter = SpotifySorter(api) {}
        sorter.decide(s, emptySet(), true)
        assertEquals(1, s.cursor)
        sorter.undo(s)
        assertEquals(0, s.cursor)
        assertEquals(0, api.posts)
    }

    @Test fun invalidDestinationsAndEmptyAddsAreRejected() = runTest {
        val api = Fake(); val s = session(); val sorter = SpotifySorter(api) {}
        assertTrue(runCatching { sorter.decide(s, emptySet(), false) }.isFailure)
        assertTrue(runCatching { sorter.decide(s, setOf("unknown"), false) }.isFailure)
        assertEquals(0, api.posts)
    }

    @Test fun duplicateSourceOccurrencesAreNotDeleted() = runTest {
        val api = Fake(); val s = session(remove = true)
        api.entries.getValue("source").add(track.uri)
        assertTrue(runCatching { SpotifySorter(api) {}.decide(s, setOf("rock"), false) }.isFailure)
        assertEquals(listOf(track.uri, track.uri), api.entries["source"])
    }

    @Test fun sourceRemovalFailureCanBeResolvedByKeepingSource() = runTest {
        val api = Fake(); val s = session(remove = true); val sorter = SpotifySorter(api) {}
        api.entries.getValue("source").add(track.uri)
        assertTrue(runCatching { sorter.decide(s, setOf("rock"), false) }.isFailure)
        sorter.keepSource(s)
        assertEquals(1, s.cursor)
        assertNull(s.pending)
        assertEquals(2, api.entries.getValue("source").size)
        sorter.undo(s)
        assertEquals(2, api.entries.getValue("source").size)
        assertTrue(api.entries.getValue("rock").isEmpty())
    }

    @Test fun interruptedUndoCanBeStoppedWithoutFurtherRemoteEdits() = runTest {
        val api = Fake(); val s = session(); val sorter = SpotifySorter(api) {}
        sorter.decide(s, setOf("rock"), false)
        api.revisions["rock"] = 50
        assertTrue(runCatching { sorter.undo(s) }.isFailure)
        sorter.keepCurrentStateAfterUndoConflict(s)
        assertNull(s.pending)
        assertNull(s.last)
        assertEquals(1, s.cursor)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }
}
