package dev.swipetune.app

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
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
        val sorted = sorter.decide(active, setOf("rock", "hindi"), false)
        assertEquals(2, api.posts)
        assertEquals(listOf(track.uri), api.entries["rock"])
        assertEquals(listOf(track.uri), api.entries["hindi"])
        assertTrue(sorted.last!!.mutations.all { it.add })
    }

    private val track = SpotifyTrack("spotify:track:one", "One", "Artist")
    private fun session(remove: Boolean = false) = SpotifySession("account", "source", "Filter later",
        listOf(SpotifyPlaylist("rock", "Rock"), SpotifyPlaylist("hindi", "Hindi Rock")), listOf(track), remove)

    /** Records every journal entry, as the app persists it, so tests can resume from the last one after a failure. */
    private class Journal {
        val saved = mutableListOf<SpotifySession>()
        val latest get() = saved.last()
        fun save(session: SpotifySession) { saved += session }
    }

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
        val s = sorter.decide(session(remove = true), targets, defer = true)
        assertEquals(0, api.posts)
        val reopened = SpotifySessionJson.decode(SpotifySessionJson.encode(s))
        assertEquals(targets.toList(), reopened.later.single().candidates)
        val promoted = sorter.decide(reopened, targets, defer = false, laterUri = track.uri)
        assertEquals(2, api.posts)
        assertEquals(listOf(track.uri), api.entries["source"])
        assertTrue(promoted.later.isEmpty())
        val again = SpotifySessionJson.decode(SpotifySessionJson.encode(promoted))
        val undone = sorter.undo(again)
        assertEquals(s.later, undone.later)
        assertEquals(1, undone.cursor)
        assertTrue(api.entries.getValue("rock").isEmpty())
        assertTrue(api.entries.getValue("hindi").isEmpty())
    }

    @Test fun changingPicksAndDismissingOnlyAffectLocalDraft() = runTest {
        val api = Fake()
        val sorter = SpotifySorter(api) {}
        var s = session(remove = true)
        s = sorter.decide(s, setOf("rock"), true)
        s = sorter.decide(s, setOf("hindi"), true, track.uri)
        assertEquals(listOf("hindi"), s.later.single().candidates)
        s = sorter.undo(s)
        assertEquals(listOf("rock"), s.later.single().candidates)
        s = sorter.decide(s, emptySet(), false, track.uri, skip = true)
        assertTrue(s.later.isEmpty())
        s = sorter.undo(s)
        assertEquals(track, s.later.single().track)
        assertEquals(0, api.posts)
        assertEquals(listOf(track.uri), api.entries["source"])
    }

    @Test fun switchingCollectionsPreservesPositionAndLaterAcrossRestarts() = runTest {
        val sorter = SpotifySorter(Fake()) {}
        val s = sorter.decide(session().copy(tracks = listOf(track, track.copy(uri = "spotify:track:two"))), setOf("rock"), true)
        val next = s.switchTo(session().copy(sourceId = SPOTIFY_LIKED))
        val saved = SpotifySessionJson.encode(next, includeTracks = false)
        val reloaded = SpotifySessionJson.decode(saved) { id -> check(id == next.deck); next.tracks }
        assertEquals(s.bookmark(), reloaded.paused.single())
        assertEquals(s.later, reloaded.later)
        val skipped = sorter.decide(reloaded, emptySet(), false, skip = true)
        assertEquals(s.later, skipped.later)
        assertTrue(runCatching { skipped.switchTo(session().copy(accountId = "different")) }.isFailure)
    }

    @Test fun removedDestinationOnRetryPreventsLossOfOriginal() = runTest {
        val api = Fake(); val journal = Journal()
        val sorter = SpotifySorter(api, journal::save)
        api.failOn = "hindi"
        assertTrue(runCatching { sorter.decide(session(remove = true), linkedSetOf("rock", "hindi"), false) }.isFailure)
        api.entries.getValue("rock").clear()
        api.failOn = null
        val interrupted = journal.latest
        assertTrue(runCatching { sorter.resume(interrupted) }.isFailure)
        assertEquals(listOf(track.uri), api.entries["source"])
        assertNull(sorter.keepSource(journal.latest).pending)
    }

    @Test fun stoppingAfterPartialAddAllowsNewSelectionWithoutRepeatingWrites() = runTest {
        val api = Fake(); val journal = Journal()
        val sorter = SpotifySorter(api, journal::save)
        api.failOn = "hindi"
        assertTrue(runCatching { sorter.decide(session(remove = true), linkedSetOf("rock", "hindi"), false) }.isFailure)
        val s = sorter.stopAdding(journal.latest)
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
        override suspend fun playlist(id: String, fresh: Boolean) = SpotifyPlaylistContents((revisions[id] ?: 0).toString(), entries.getValue(id).toList())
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
        val api = Fake()
        val s = SpotifySorter(api) {}.decide(session(), setOf("rock", "hindi"), false)
        assertEquals(listOf(track.uri), api.entries["rock"])
        assertEquals(listOf(track.uri), api.entries["hindi"])
        assertEquals(listOf(track.uri), api.entries["source"])
        assertEquals(1, s.cursor)
    }

    @Test fun undoPreservesPreexistingDestinationMembership() = runTest {
        val api = Fake()
        api.entries.getValue("rock").add(track.uri)
        val sorter = SpotifySorter(api) {}
        val s = sorter.undo(sorter.decide(session(), setOf("rock", "hindi"), false))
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
        val resumed = SpotifySorter(api) {}.resume(reopened)
        assertEquals(2, api.posts)
        assertTrue(api.entries.getValue("source").isEmpty())
        assertEquals(1, resumed.cursor)
        assertEquals(0, reopened.cursor)
    }

    @Test fun timeoutAfterCommitChecksMembershipAndPreservesAmbiguousWriteOnUndo() = runTest {
        val api = Fake(); val s = session(); var disk = ""
        val sorter = SpotifySorter(api) { disk = SpotifySessionJson.encode(it) }
        api.timeoutAfterAdd = true
        assertTrue(runCatching { sorter.decide(s, setOf("rock"), false) }.isFailure)
        val reopened = SpotifySessionJson.decode(disk)
        val next = SpotifySorter(api) {}
        val resumed = next.resume(reopened)
        assertEquals(1, api.posts)
        assertNotNull(resumed.note)
        next.undo(resumed)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }

    @Test fun undoRefusesToRemoveSongsAfterExternalPlaylistChange() = runTest {
        val api = Fake(); val sorter = SpotifySorter(api) {}
        val s = sorter.decide(session(), setOf("rock"), false)
        api.revisions["rock"] = 50
        assertTrue(runCatching { sorter.undo(s) }.isFailure)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }

    @Test fun sourceRemovalOccursAfterAddsAndUndoRestoresOriginalPosition() = runTest {
        val api = Fake(); val sorter = SpotifySorter(api) {}
        api.entries.getValue("source").add(0, "spotify:track:before")
        val s = sorter.decide(session(remove = true), setOf("rock"), false)
        assertEquals(listOf("spotify:track:before"), api.entries["source"])
        sorter.undo(s)
        assertEquals(listOf("spotify:track:before", track.uri), api.entries["source"])
        assertTrue(api.entries.getValue("rock").isEmpty())
    }

    @Test fun deferAndUndoMakeNoRemoteWrites() = runTest {
        val api = Fake(); val sorter = SpotifySorter(api) {}
        val deferred = sorter.decide(session(), emptySet(), true)
        assertEquals(1, deferred.cursor)
        assertEquals(0, sorter.undo(deferred).cursor)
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
        val api = Fake(); val journal = Journal(); val sorter = SpotifySorter(api, journal::save)
        api.entries.getValue("source").add(track.uri)
        assertTrue(runCatching { sorter.decide(session(remove = true), setOf("rock"), false) }.isFailure)
        val s = sorter.keepSource(journal.latest)
        assertEquals(1, s.cursor)
        assertNull(s.pending)
        assertEquals(2, api.entries.getValue("source").size)
        sorter.undo(s)
        assertEquals(2, api.entries.getValue("source").size)
        assertTrue(api.entries.getValue("rock").isEmpty())
    }

    @Test fun interruptedUndoCanBeStoppedWithoutFurtherRemoteEdits() = runTest {
        val api = Fake(); val journal = Journal(); val sorter = SpotifySorter(api, journal::save)
        val sorted = sorter.decide(session(), setOf("rock"), false)
        api.revisions["rock"] = 50
        assertTrue(runCatching { sorter.undo(sorted) }.isFailure)
        val s = sorter.keepCurrentStateAfterUndoConflict(journal.latest)
        assertNull(s.pending)
        assertNull(s.last)
        assertEquals(1, s.cursor)
        assertEquals(listOf(track.uri), api.entries["rock"])
    }

    @Test fun everyJournalEntryIsADistinctSnapshotThatIsNeverChangedLater() = runTest {
        val api = Fake()
        // Encode at save time: a later in-place change would make the re-encoded snapshot differ.
        val saved = mutableListOf<Triple<SpotifySession, String, Int>>()
        val sorter = SpotifySorter(api) { saved += Triple(it, SpotifySessionJson.encode(it), api.posts) }
        val original = session(remove = true)
        val done = sorter.decide(original, setOf("rock"), false)

        assertNull(original.pending); assertNull(original.last); assertEquals(0, original.cursor)
        assertSame(done, saved.last().first)
        assertEquals(saved.size, saved.map { it.first }.distinct().size)
        saved.forEach { (s, json, _) -> assertEquals(json, SpotifySessionJson.encode(s)) }

        // Intent, then rock started, rock done, source started, source done, decision finished.
        assertEquals(6, saved.size)
        val (beforeWrite, json, postsAtSave) = saved[1]
        val rock = beforeWrite.pending!!.decision.mutations.first()
        assertTrue(rock.started); assertFalse(rock.complete); assertFalse(rock.changed)
        assertEquals("0", rock.before)
        assertEquals(0, postsAtSave)
        assertEquals(beforeWrite, SpotifySessionJson.decode(json))
        val afterWrite = saved[2].first.pending!!.decision.mutations.first()
        assertTrue(afterWrite.complete && afterWrite.changed)
        assertEquals(1, saved[2].third)
        assertNull(done.pending)
        assertEquals(1, done.cursor)
        assertTrue(done.last!!.mutations.all { it.complete })
    }

    @Test fun failedWriteLeavesTheStartedEntryAsTheLatestJournalEntry() = runTest {
        val api = Fake(); val journal = Journal(); val sorter = SpotifySorter(api, journal::save)
        val original = session()
        api.failOn = "rock"
        assertTrue(runCatching { sorter.decide(original, setOf("rock"), false) }.isFailure)
        assertNull(original.pending)
        val op = journal.latest.pending!!.decision.mutations.single()
        assertTrue(op.started); assertFalse(op.complete)
        // The pre-write entry was saved before the started one and still shows the untouched intent.
        val intent = journal.saved[journal.saved.size - 2].pending!!.decision.mutations.single()
        assertFalse(intent.started)
        api.failOn = null
        val resumed = sorter.resume(journal.latest)
        assertEquals(1, api.posts)
        assertEquals(1, resumed.cursor)
        assertTrue(op.started && !op.complete)
    }

    @Test fun sessionSavedByEarlierBuildsResumesTheInterruptedWrite() = runTest {
        val api = Fake()
        // Exact shape written before sessions became immutable: rock's POST was sent but its response was lost.
        val saved = """{"accountId":"account","sourceId":"source","sourceName":"Filter later","removeFromSource":false,
            "cursor":0,"destinations":[{"id":"rock","name":"Rock","owned":true}],"deck":"d",
            "tracks":[{"uri":"spotify:track:one","title":"One","artist":"Artist","album":"","artwork":"","duration":0}],
            "later":[],"paused":[],"pending":{"undo":false,"decision":{"uri":"spotify:track:one","destinations":["rock"],
            "deferred":false,"fromLater":false,"skipped":false,"previousIndex":-1,"mutations":[{"id":"rock","add":true,
            "started":true,"before":"0","after":"","complete":false,"changed":false,"originalPosition":-1}]}}}"""
        api.entries.getValue("rock").add(track.uri); api.revisions["rock"] = 1
        val reopened = SpotifySessionJson.decode(saved)
        assertTrue(reopened.pending!!.decision.mutations.single().started)
        val resumed = SpotifySorter(api) {}.resume(reopened)
        assertEquals(0, api.posts)
        assertEquals(1, resumed.cursor)
        assertFalse(resumed.last!!.mutations.single().changed)
        assertNotNull(resumed.note)
    }

    /** An in-memory Spotify with snapshot semantics, behind the real [SpotifyApi]. */
    private class FakeSpotify(val lists: MutableMap<String, MutableList<String>>, private val destinations: Set<String>) : SpotifyHttp {
        private val revisions = mutableMapOf<String, Int>()
        /** Runs after the client read the playlist and before the server applies its POST. */
        var beforePost: (String) -> Unit = {}
        val writes = mutableListOf<String>()
        val unauthorizedDeletes = mutableListOf<String>()

        fun snapshot(id: String) = "$id@${revisions[id] ?: 0}"
        fun edit(id: String, change: MutableList<String>.() -> Unit) {
            lists.getValue(id).change()
            revisions[id] = (revisions[id] ?: 0) + 1
        }

        @Synchronized override fun send(url: String, method: String, body: String?, token: String?, contentType: String): SpotifyResponse {
            assertEquals("test-token", token)
            val path = java.net.URI(url).path.removePrefix("/v1/playlists/").split("/")
            val id = path[0]
            val items = lists.getValue(id)
            val json = when {
                method == "GET" && path.size == 1 -> JSONObject().put("snapshot_id", snapshot(id))
                method == "GET" -> JSONObject().put("offset", 0).put("total", items.size)
                    .put("items", JSONArray(items.map { JSONObject().put("item", JSONObject().put("uri", it)) }))
                method == "POST" -> {
                    beforePost(id)
                    val request = JSONObject(body!!)
                    val uri = request.getJSONArray("uris").getString(0)
                    writes += "POST $id $uri"
                    edit(id) { add(if (request.has("position")) request.getInt("position") else size, uri) }
                    JSONObject().put("snapshot_id", snapshot(id))
                }
                method == "DELETE" -> {
                    val uri = JSONObject(body!!).getJSONArray("items").getJSONObject(0).getString("uri")
                    writes += "DELETE $id $uri"
                    if (destinations.any { uri !in lists.getValue(it) }) unauthorizedDeletes += uri
                    edit(id) { removeAll { it == uri } }
                    JSONObject().put("snapshot_id", snapshot(id))
                }
                else -> error("Unexpected $method $url")
            }
            return SpotifyResponse(200, json.toString())
        }
    }

    private class MemoryCredentials : CredentialStore {
        private var root = JSONObject().put("access_token", "test-token").put("refresh_token", "refresh")
            .put("expires_at", Long.MAX_VALUE / 2)
        override fun read() = JSONObject(root.toString())
        override fun write(value: JSONObject) { root = value }
    }

    @Test fun concurrentDestinationEditCannotLeaveAMovedSongInNeitherPlaylist() = runTest {
        val a = track; val b = track.copy(uri = "spotify:track:two")
        val server = FakeSpotify(mutableMapOf("source" to mutableListOf(a.uri, b.uri), "rock" to mutableListOf(b.uri)), setOf("rock"))
        // Another client removes B after the destination read but before our POST of A.
        server.beforePost = { id -> server.beforePost = {}; server.edit(id) { remove(b.uri) } }
        val sorter = SpotifySorter(SpotifyApi(MemoryCredentials(), server)) {}
        var s = session(remove = true).copy(destinations = listOf(SpotifyPlaylist("rock", "Rock")), tracks = listOf(a, b))
        s = sorter.decide(s, setOf("rock"), false)
        s = sorter.decide(s, setOf("rock"), false)
        assertEquals(2, s.cursor)
        assertTrue(server.unauthorizedDeletes.isEmpty())
        for (uri in listOf(a.uri, b.uri)) assertTrue(uri in server.lists.getValue("rock") || uri in server.lists.getValue("source"))
        assertEquals(listOf("POST rock ${a.uri}", "DELETE source ${a.uri}", "POST rock ${b.uri}", "DELETE source ${b.uri}"), server.writes)
        assertEquals(listOf(a.uri, b.uri), server.lists["rock"])
        assertTrue(server.lists.getValue("source").isEmpty())
    }
}
