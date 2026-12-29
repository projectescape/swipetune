package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemapCarryOverTest {
    private fun song(id: Int, file: String) =
        SongRef("content://media/external/audio/media/$id", file, title = file.substringBefore('.'), durationMs = 200_000)

    private val edit = SongEdit("old-stamp", "track", "Unknown artist", "Unknown album", 0, 0, null, null)

    @Test fun editMovesToTheRemappedSongWithANewStamp() {
        val saved = song(1, "track.mp3").copy(title = "Fixed title", artist = "Fixed artist", edit = edit)
        val scanned = listOf(song(9, "track.mp3"))
        val moved = remapMapping(PersistedState(songs = listOf(saved), mediaStoreVersion = "a"), scanned)
        assertEquals(mapOf(saved.uri to scanned[0].uri), moved.verified)
        val carried = carryEdits(listOf(saved), scanned, moved.verified) { "new-stamp" }.single()
        assertEquals("Fixed title", carried.title)
        assertEquals("Fixed artist", carried.artist)
        assertEquals("new-stamp", carried.edit?.stamp)
    }

    @Test fun editIsNotCarriedWithoutAFileVersion() {
        val saved = song(1, "track.mp3").copy(title = "Fixed", edit = edit)
        val scanned = listOf(song(9, "track.mp3"))
        val carried = carryEdits(listOf(saved), scanned, mapOf(saved.uri to scanned[0].uri)) { null }.single()
        assertNull(carried.edit)
    }

    @Test fun unmovedSongsAreUntouched() {
        val a = song(1, "a.mp3").copy(edit = edit)
        assertTrue(carryEdits(listOf(a), listOf(song(1, "a.mp3")), mapOf(a.uri to a.uri)) { "s" }.single().edit == null)
    }

    @Test fun folderPathsKeepSameNamedFoldersApart() {
        val a = SongRef("1", "a.mp3", folderName = "Live", folderPath = "Music/BandA/Live")
        val b = SongRef("2", "b.mp3", folderName = "Live", folderPath = "Music/BandB/Live")
        assertEquals(2, listOf(a, b).groupBy { it.folderKey }.size)
        assertTrue(a.inReviewScope("Live")) // scope saved before paths existed
        assertTrue(a.inReviewScope(pathScope("Music/BandA/Live")))
        assertTrue(!b.inReviewScope(pathScope("Music/BandA/Live")))
    }

    @Test fun aTopLevelFolderScopeDoesNotAdmitNestedFoldersWithItsName() {
        val root = SongRef("1", "a.mp3", folderName = "Live", folderPath = "Live")
        val nested = SongRef("2", "b.mp3", folderName = "Live", folderPath = "Music/Band/Live")
        assertTrue(root.inReviewScope(pathScope(root.folderKey)))
        assertTrue(!nested.inReviewScope(pathScope(root.folderKey)))
        // Only a scope saved before paths existed still matches by folder name.
        assertTrue(nested.inReviewScope("Live"))
        assertEquals("Live", reviewScopeLabel(pathScope("Live")))
        assertEquals("Live", reviewScopeLabel("Live"))
    }
}
