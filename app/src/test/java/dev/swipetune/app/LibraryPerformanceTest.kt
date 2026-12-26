package dev.swipetune.app

import org.junit.Assert.*
import org.junit.Test

class LibraryPerformanceTest {
    private fun row(id: Int) = SongRef("song:$id", "Song $id.mp3").toEntity("test", 10)

    @Test fun unchangedLibraryNeedsNoWrites() {
        val before = List(10_000, ::row)
        val after = before.asReversed().map { it.copy(lastIndexedMs = 20) }
        val changes = indexChanges(before, after)
        assertTrue(changes.changed.isEmpty())
        assertTrue(changes.missing.isEmpty())
    }

    @Test fun sameUriDoesNotHideEditsOrReplacementFiles() {
        val original = List(5, ::row)
        val incoming = listOf(row(0), row(1).copy(trackNumber = 7), row(2).copy(dateModifiedMs = 9),
            row(3).copy(artistDisplay = "Updated"), row(5))
        val changes = indexChanges(original, incoming)
        assertEquals(incoming.drop(1), changes.changed)
        assertEquals(listOf(row(4).uri), changes.missing)
    }

    @Test fun cachedViewsReflectEachNewReviewDecision() {
        val songs = List(1000) { SongRef("song:$it", "Track $it") }
        val first = AppUiState(songs = songs, nowPlayingUri = "song:999")
        assertSame(first.visibleSongs, first.visibleSongs)
        assertEquals(songs.last(), first.nowPlayingSong)
        val next = first.copy(decisions = mapOf("song:999" to ReviewDecision.REJECTED), nowPlayingUri = null)
        assertEquals(songs.dropLast(1), next.visibleSongs)
        assertEquals(listOf(songs.last()), next.rejectedSongs)
        assertNull(next.nowPlayingSong)
    }

    @Test fun sharedPagerOrderMatchesIndependentSorting() {
        val songs = List(32) { i -> SongRef("song:$i", "Song $i", artist = "Artist ${i%5}",
            album = "Record ${i%3}", trackNumber = 32 - i) }
        val favorites = setOf("song:2", "song:27")
        val history = listOf(HistorySummary("song:27", 2, 1, 50), HistorySummary("song:2", 1, 1, 25))
        for (sort in LibrarySort.entries) for (albumSort in AlbumSort.entries) {
            val order = LibraryOrder(songs, sort, albumSort)
            for (page in LibraryView.entries) {
                assertEquals(librarySongsForView(songs, favorites, history, "", sort, page, albumSort),
                    order.songs(page, favorites, history))
            }
            assertSame(order.songs(LibraryView.SONGS, favorites, history),
                order.songs(LibraryView.ARTISTS, favorites, history))
        }
    }
}
