package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StateChangesTest {
    private val songs = List(10_000) { SongRef("content://media/external/audio/media/$it", "Song $it.mp3") }
    private val reviewing = PersistedState(songs = songs, swipeOrder = songs.map(SongRef::uri), mediaStoreVersion = "v1")

    @Test fun swipeWritesOneDecisionOneHistoryRowAndTheCursor() {
        val first = ReviewQueue.applyDecision(reviewing, ReviewDecision.KEPT)
        val second = ReviewQueue.applyDecision(first, ReviewDecision.REJECTED)
        val changes = stateChanges(first, second)
        assertNull(changes.library)
        assertTrue(changes.songs.isEmpty())
        assertNull(changes.queue)
        assertEquals(mapOf(songs[1].uri to ReviewDecision.REJECTED), changes.decisions.upserted)
        assertTrue(changes.decisions.removed.isEmpty())
        assertEquals(ListEdit(1, listOf(ReviewEntry(songs[1].uri, ReviewDecision.REJECTED))), changes.history)
        assertEquals(2, changes.session?.swipeCursor)
        assertNull(changes.appearance)
    }

    @Test fun undoRemovesOneDecisionAndOneHistoryRow() {
        val decided = ReviewQueue.applyDecision(ReviewQueue.applyDecision(reviewing, ReviewDecision.KEPT), ReviewDecision.KEPT)
        val changes = stateChanges(decided, ReviewQueue.undo(decided))
        assertEquals(listOf(songs[1].uri), changes.decisions.removed)
        assertEquals(ListEdit(1, emptyList<ReviewEntry>()), changes.history)
        assertEquals(1, changes.session?.swipeCursor)
    }

    @Test fun missingSongsWriteOnlyWhatChanged() {
        val away = SongRef("gone", "Gone.mp3", title = "Gone", artist = "A")
        val absent = reviewing.copy(missingSongs = listOf(away))
        val added = stateChanges(reviewing, absent)
        assertEquals(listOf(away), added.missingSongs)
        assertTrue(added.missingSongsRemoved.isEmpty())
        assertTrue(stateChanges(absent, absent.copy(missingSongs = listOf(away.copy()))).isEmpty)

        val dropped = stateChanges(absent, reviewing)
        assertEquals(listOf("gone"), dropped.missingSongsRemoved)
        assertTrue(dropped.missingSongs.isEmpty())

        // The one-time import of a state file that kept absent songs carries them into Room.
        val imported = stateChanges(PersistedState(), parsePersistedState(encodePersistedState(absent)))
        assertEquals(listOf(away), imported.missingSongs)

        // Listed as present too: the library wins, and the details are not kept as absent.
        val both = absent.copy(songs = songs + away)
        val changes = stateChanges(absent, both)
        assertEquals(listOf("gone"), changes.missingSongsRemoved)
        assertTrue(changes.missingSongs.isEmpty())
    }

    @Test fun equalSnapshotsWriteNothing() {
        assertTrue(stateChanges(reviewing, reviewing).isEmpty)
        // Rebuilt from the same values, as after a reload, still nothing to write.
        val rebuilt = reviewing.copy(songs = songs.toList(), swipeOrder = reviewing.swipeOrder.toList(), favorites = setOf())
        assertTrue(stateChanges(reviewing, rebuilt).isEmpty)
    }

    @Test fun deletedSongsLeaveTheLibraryAndTheirData() {
        val gone = songs[3].uri
        val before = reviewing.copy(favorites = setOf(gone, songs[4].uri), decisions = mapOf(gone to ReviewDecision.REJECTED))
        val after = before.copy(
            songs = before.songs.filterNot { it.uri == gone },
            favorites = before.favorites - gone,
            decisions = before.decisions - gone,
            swipeOrder = before.swipeOrder - gone,
        )
        val changes = stateChanges(before, after)
        assertEquals(after.songs, changes.library)
        assertTrue(changes.songs.isEmpty())
        assertEquals(listOf(gone), changes.favoritesRemoved)
        assertEquals(listOf(gone), changes.decisions.removed)
        assertEquals(ListEdit(3, reviewing.swipeOrder.drop(4)), changes.queue)
    }

    @Test fun songEditRewritesOnlyThatSong() {
        val edited = songs[5].copy(title = "Better", edit = SongEdit("stamp", "Song 5", "Unknown artist", "Unknown album", 0, 0, null, null))
        val after = reviewing.copy(songs = songs.map { if (it.uri == edited.uri) edited else it })
        val changes = stateChanges(reviewing, after)
        assertNull(changes.library)
        assertEquals(listOf(edited), changes.songs)
    }

    @Test fun playlistEditsTouchOnlyTheChangedTail() {
        val mix = UserPlaylist("mix", "Mix", listOf("a", "b", "c"))
        val other = UserPlaylist("other", "Other", listOf("x"))
        val before = PersistedState(playlists = listOf(mix, other))
        val appended = before.copy(playlists = listOf(mix.copy(songUris = mix.songUris + "d"), other))
        assertEquals(listOf(PlaylistChange(appended.playlists[0], 0, ListEdit(3, listOf("d")))), stateChanges(before, appended).playlists)

        val moved = before.copy(playlists = listOf(mix.copy(songUris = listOf("a", "c", "b")), other))
        assertEquals(ListEdit(1, listOf("c", "b")), stateChanges(before, moved).playlists.single().items)

        val renamed = before.copy(playlists = listOf(mix.copy(name = "Renamed"), other))
        assertNull(stateChanges(before, renamed).playlists.single().items)

        val deleted = before.copy(playlists = listOf(other))
        val changes = stateChanges(before, deleted)
        assertEquals(listOf("mix"), changes.playlistsRemoved)
        // The remaining playlist moved up, so its position is rewritten but not its songs.
        assertEquals(listOf(PlaylistChange(other, 0, null)), changes.playlists)
    }

    @Test fun listEditKeepsTheLongestSharedPrefix() {
        assertNull(listEdit(listOf(1, 2), listOf(1, 2)))
        assertEquals(ListEdit(2, listOf(3)), listEdit(listOf(1, 2), listOf(1, 2, 3)))
        assertEquals(ListEdit(1, emptyList<Int>()), listEdit(listOf(1, 2), listOf(1)))
        assertEquals(ListEdit(0, listOf(9)), listEdit(listOf(1, 2), listOf(9)))
    }

    @Test fun settingsChangesAreIsolated() {
        val changes = stateChanges(reviewing, reviewing.copy(themeMode = ThemeMode.DARK, albumSort = AlbumSort.TITLE))
        assertEquals(AppearanceSettings(themeMode = ThemeMode.DARK, albumSort = AlbumSort.TITLE), changes.appearance)
        assertNull(changes.session)
        assertNull(changes.history)
    }
}

class LegacyImportTest {
    private val json = """
        {"folderUri":"content://tree/primary%3AMusic",
         "songs":[
           {"uri":"u1","fileName":"one.mp3","title":"Edited","artist":"A","album":"Al","albumArtist":"Various Artists",
            "folderName":"Rock","genre":"Pop","durationMs":1000,"discNumber":1,"trackNumber":2,
            "edit":{"stamp":"s1","title":"One","artist":"A","album":"Al","track":2,"disc":1,"recording":"","cover":"","isrcs":""}},
           {"uri":"u2","fileName":"two.mp3"},
           {"uri":"u2","fileName":"duplicate.mp3"}],
         "decisions":{"u1":"KEPT","gone":"REJECTED","bad":"MAYBE"},
         "swipeOrder":["u1","u2","gone"],"swipeCursor":1,
         "history":[{"uri":"u1","decision":"KEPT"}],
         "reviewFolderName":"Rock",
         "favorites":["u2","gone"],
         "playlists":[{"id":"p2","name":"Second","songs":["u2","gone","u2"],"coverUri":""},
                      {"id":"p1","name":"First","songs":["u1"],"coverUri":"content://cover"}],
         "themeMode":"DARK","dynamicColor":false,"artworkAtmosphere":false,"expressiveMotion":false,
         "albumSort":"ARTIST","mediaStoreVersion":"ms-7","compactLibraryRows":true}
    """.trimIndent()

    @Test fun everyPartOfTheJsonStateIsImported() {
        val parsed = parsePersistedState(json)
        val changes = stateChanges(PersistedState(), parsed)

        assertEquals(listOf("u1", "u2"), changes.library?.map(SongRef::uri))
        val edited = changes.songs.first { it.uri == "u1" }
        assertEquals("Various Artists", edited.albumArtist)
        assertEquals("One", edited.edit?.title)
        assertEquals("two.mp3", changes.songs.first { it.uri == "u2" }.fileName)

        // Data for songs that aren't in the library is kept: there's no foreign key to drop it.
        assertEquals(mapOf("u1" to ReviewDecision.KEPT, "gone" to ReviewDecision.REJECTED), changes.decisions.upserted)
        assertEquals(listOf("u2", "gone"), changes.favoritesAdded)
        assertEquals(
            listOf(
                PlaylistChange(parsed.playlists[0], 0, ListEdit(0, listOf("u2", "gone", "u2"))),
                PlaylistChange(parsed.playlists[1], 1, ListEdit(0, listOf("u1"))),
            ),
            changes.playlists,
        )
        assertEquals("content://cover", changes.playlists[1].playlist.coverUri)
        assertEquals(ListEdit(0, listOf("u1", "u2", "gone")), changes.queue)
        assertEquals(ListEdit(0, listOf(ReviewEntry("u1", ReviewDecision.KEPT))), changes.history)
        assertEquals(LibrarySession("content://tree/primary%3AMusic", "ms-7", "Rock", 1), changes.session)
        assertEquals(AppearanceSettings(ThemeMode.DARK, false, false, false, true, AlbumSort.ARTIST), changes.appearance)
    }

    @Test fun importingTwiceChangesNothing() {
        // After the import Room holds exactly the parsed state, so a retried import is a no-op.
        assertTrue(stateChanges(parsePersistedState(json), parsePersistedState(json)).isEmpty)
    }

    @Test fun backupStateJsonRoundTrips() {
        val state = parsePersistedState(json)
        assertEquals(state, parsePersistedState(encodePersistedState(state), strict = true))
    }

    @Test fun trackRowsKeepEditsAndAlbumArtist() {
        val song = parsePersistedState(json).songs.first()
        assertEquals(song, song.toEntity("saved", 1).toSongRef())
    }
}

class FolderPathTest {
    @Test fun pathDocumentIdsGiveTheRealFolder() {
        assertEquals("Music/Rock", documentFolderPath("primary:Music/Rock/song.mp3", "song.mp3", "Rock"))
        assertEquals("Download/Rock", documentFolderPath("primary:Download/Rock/song.mp3", "song.mp3", "Rock"))
        assertEquals("1A2B-3C4D:Music/Rock", documentFolderPath("1A2B-3C4D:Music/Rock/song.mp3", "song.mp3", "Rock"))
        assertEquals("", documentFolderPath("primary:song.mp3", "song.mp3", "Internal"))
    }

    @Test fun opaqueDocumentIdsUseTheWalkedPath() {
        assertEquals("Picked/Rock", documentFolderPath("msf:42", "song.mp3", "Picked/Rock"))
        assertEquals("Picked/Rock", documentFolderPath("1234", "song.mp3", "Picked/Rock"))
        assertEquals("Picked/Rock", documentFolderPath(null, "song.mp3", "Picked/Rock"))
    }
}

class SongIndexTest {
    @Test fun copiesShareTheUriIndex() {
        val songs = List(1_000) { SongRef("song:$it", "Track $it") }
        val state = AppUiState(songs = songs, swipeOrder = listOf("song:500"), nowPlayingUri = "song:999")
        assertSame(state.songsByUri, state.copy(isPlaying = true).songsByUri)
        assertSame(state.visibleSongs, state.copy(isPlaying = true).visibleSongs)
        assertEquals(songs[500], state.currentSwipeSong)
        assertEquals(songs[999], state.copy(isPlaying = true).nowPlayingSong)
        assertNull(state.song("missing"))
    }

    @Test fun emptyScanNeverMarksTheIndexMissing() {
        val rows = List(3) { SongRef("song:$it", "Song $it.mp3").toEntity("test", 1) }
        assertTrue(indexChanges(rows, emptyList()).missing.isEmpty())
    }
}
