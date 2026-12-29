package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlbumIdentityTest {
    @Test fun compilationTracksShareOneAlbum() {
        val a = SongRef("1", "a.mp3", artist = "Artist A", album = "Now 50", albumArtist = "Various Artists")
        val b = SongRef("2", "b.mp3", artist = "Artist B", album = "Now 50", albumArtist = "Various Artists")
        assertEquals(a.albumGroupKey, b.albumGroupKey)
    }

    @Test fun sameTitleByDifferentAlbumArtistsStaysApart() {
        val a = SongRef("1", "a.mp3", album = "Greatest Hits", albumArtist = "Queen")
        val b = SongRef("2", "b.mp3", album = "Greatest Hits", albumArtist = "ABBA")
        assertNotEquals(a.albumGroupKey, b.albumGroupKey)
    }

    @Test fun artistNamesWithCommasAndAmpersandsStayWhole() {
        assertEquals(listOf("Simon & Garfunkel"), splitArtistCredits("Simon & Garfunkel"))
        assertEquals(listOf("Earth, Wind & Fire"), splitArtistCredits("Earth, Wind & Fire"))
        assertEquals(listOf("Tyler, The Creator"), splitArtistCredits("Tyler, The Creator"))
    }

    @Test fun explicitCreditSeparatorsStillSplit() {
        assertEquals(listOf("Calvin Harris", "Rihanna"), splitArtistCredits("Calvin Harris feat. Rihanna"))
        assertEquals(listOf("A", "B"), splitArtistCredits("A; B"))
        assertEquals(listOf("A", "B"), splitArtistCredits("A ft. B"))
        assertEquals(listOf("Unknown artist"), splitArtistCredits(""))
    }
}
