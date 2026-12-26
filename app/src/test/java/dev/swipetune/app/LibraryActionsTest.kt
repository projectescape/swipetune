package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryActionsTest {
    private val a = SongRef("a", "A.mp3", album = "Record", trackNumber = 3)
    private val z = SongRef("z", "Z.mp3", album = "Record", genre = "Hindi Rock", trackNumber = 1)
    private val library = listOf(a, z)
    private val recent = listOf(
        HistorySummary("z", 12, 1, 5000),
        HistorySummary("missing", 10, 1, 5000),
        HistorySummary("a", 9, 1, 5000),
    )

    private fun songs(view: LibraryView, search: String = "") =
        librarySongsForView(library, setOf(z.uri), recent, search, LibrarySort.TITLE, view)

    @Test fun historyRetainsRecencyRegardlessOfLibrarySort() {
        assertEquals(listOf(z, a), songs(LibraryView.HISTORY))
    }

    @Test fun albumsUseTrackNumbers() {
        assertEquals(listOf(z, a), songs(LibraryView.ALBUMS))
    }

    @Test fun separateTrackTagsOverridePackedNumbersAndParseTotals() {
        assertEquals(3 to 2, albumPosition(2003, null, null))
        assertEquals(10 to 1, albumPosition(2003, " 010 /12", "1/2"))
        assertEquals(2 to 1, albumPosition(1002, "bad", "-1"))
        assertEquals(0 to 0, albumPosition(-1, null, null))
        assertEquals(0 to 2, albumPosition(2000, null, null))
    }

    @Test fun albumOrderRespectsDiscBoundariesAndLeavesUnknownTracksLast() {
        val ten = a.copy(uri = "ten", trackNumber = 10, discNumber = 1)
        val secondDisc = z.copy(uri = "second", discNumber = 2)
        val unknown = a.copy(uri = "unknown", trackNumber = 0)
        val tracks = listOf(unknown, secondDisc, ten, a, z)
        fun sorted(order: AlbumSort) = librarySongsForView(
            tracks, emptySet(), emptyList(), "", LibrarySort.ARTIST, LibraryView.ALBUMS, order,
        )
        assertEquals(listOf(z, a, ten, secondDisc, unknown), sorted(AlbumSort.TRACK))
        assertEquals(listOf(secondDisc, ten, a, z, unknown), sorted(AlbumSort.TRACK_DESC))
    }

    @Test fun albumSortDoesNotChangeSongsTabAndDoesNotIgnoreSearch() {
        val tracks = listOf(a.copy(artist = "Y"), z.copy(artist = "B"))
        fun sorted(view: LibraryView, order: AlbumSort, query: String = "") = librarySongsForView(
            tracks, emptySet(), emptyList(), query, LibrarySort.TITLE, view, order,
        )
        assertEquals(tracks, sorted(LibraryView.ALBUMS, AlbumSort.TITLE))
        assertEquals(tracks.reversed(), sorted(LibraryView.ALBUMS, AlbumSort.ARTIST))
        assertEquals(tracks, sorted(LibraryView.SONGS, AlbumSort.ARTIST))
        assertEquals(listOf(tracks.last()), sorted(LibraryView.ALBUMS, AlbumSort.TRACK, "Hindi"))
    }

    @Test fun trackAndDiscSurviveDatabaseMapping() {
        val song = z.copy(discNumber = 3)
        assertEquals(song, song.toEntity("test", 0).toSongRef())
    }

    @Test fun searchIncludesGenreAndTrimsWhitespace() {
        assertEquals(listOf(z), songs(LibraryView.SONGS, "  rock  "))
        assertTrue(songs(LibraryView.FAVORITES, "missing artist").isEmpty())
    }

    @Test fun favoritesAreScopedToVisibleTracks() {
        assertEquals(listOf(z), songs(LibraryView.FAVORITES))
        assertTrue(librarySongsForView(listOf(a), setOf(z.uri), recent, "", LibrarySort.TITLE, LibraryView.FAVORITES).isEmpty())
    }

    @Test fun addMultipleKeepsEarlierOrderAndAvoidsDuplicates() {
        val lists = listOf(UserPlaylist("1", "One", listOf("c", "a")), UserPlaylist("2", "Two"), UserPlaylist("3", "Three"))
        val added = lists.addSongs(setOf("1", "2"), listOf("z", "a", "z"))
        assertEquals(listOf("c", "a", "z"), added[0].songUris)
        assertEquals(listOf("z", "a"), added[1].songUris)
        assertEquals(lists[2], added[2])
        assertEquals(added, added.addSongs(setOf("1", "2"), listOf("z", "a")))
    }

    @Test fun spotifyEditionsKeepDurationsAndOldSessionsStillLoad() {
        val tracks = listOf(SpotifyTrack("spotify:track:x", "Title", "Artist", durationMs = 183000))
        val encoded = SpotifySessionJson.encodeTracks(tracks)
        assertEquals(tracks, SpotifySessionJson.decodeTracks(encoded))
        val old = org.json.JSONArray(encoded)
        old.getJSONObject(0).remove("duration")
        assertEquals(0L, SpotifySessionJson.decodeTracks(old.toString()).single().durationMs)
    }

    @Test fun spotifyReceiptDoesNotCountExistingMembershipsAsNew() {
        val oneNew = SpotifyDecision("uri", listOf("a", "b"), false, listOf(
            SpotifyMutation("a", add = true, changed = true),
            SpotifyMutation("b", add = true, changed = false),
        ))
        assertEquals("Added to 1 playlist", oneNew.summary())
        assertEquals("Already in the selected playlists", oneNew.copy(mutations = oneNew.mutations.drop(1)).summary())
        assertEquals("Saved for later", oneNew.copy(deferred = true, mutations = emptyList()).summary())
    }
}
