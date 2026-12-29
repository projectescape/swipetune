package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uPlaylistTest {
    @Test
    fun normalizeStripsStoragePrefixesAndSeparators() {
        assertEquals("Music/Album/01 Song.mp3", M3uPaths.normalize("/storage/emulated/0/Music/Album/01 Song.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("/sdcard/Music/a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("/mnt/sdcard/Music/a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("/storage/1A2B-3C4D/Music/a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("Music\\a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("C:\\Music\\a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("./Music/a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("../../Music/a.mp3"))
        assertEquals("Music/a.mp3", M3uPaths.normalize("primary:Music/a.mp3"))
        assertEquals("Music/a b+c.mp3", M3uPaths.normalize("file:///storage/emulated/0/Music/a%20b+c.mp3"))
        assertEquals("a.mp3", M3uPaths.normalize("a.mp3"))
    }

    private val songs = listOf(
        SongRef("content://media/1", "01 Song.mp3"),
        SongRef("content://media/2", "01 Song.mp3"),
        SongRef("content://media/3", "Unique.flac"),
        SongRef("content://media/4", "Other.mp3"),
    )
    private val matcher = M3uMatcher(
        songs,
        mapOf(
            "content://media/1" to "Music/Album A/01 Song.mp3",
            "content://media/2" to "Music/Album B/01 Song.mp3",
            "content://media/3" to "Music/Unique.flac",
            "content://media/4" to "Download/Other.mp3",
        ),
    )

    @Test
    fun matchesRelativePathsCaseInsensitively() {
        assertEquals("content://media/1", matcher.match("music/album a/01 song.MP3"))
        assertEquals("content://media/2", matcher.match("/storage/emulated/0/Music/Album B/01 Song.mp3"))
        // Entry with a shorter path than the library still matches by suffix.
        assertEquals("content://media/2", matcher.match("Album B\\01 Song.mp3"))
        // Entry with extra leading folders from another device's layout.
        assertEquals("content://media/1", matcher.match("/home/me/Library/Music/Album A/01 Song.mp3"))
    }

    @Test
    fun fallsBackToUniqueFileName() {
        assertEquals("content://media/3", matcher.match("Elsewhere/unique.flac"))
        assertEquals("content://media/3", matcher.match("Unique.flac"))
        assertEquals("content://media/4", matcher.match("Other.mp3"))
        // Two library files share this name and the path doesn't disambiguate.
        assertNull(matcher.match("Album C/01 Song.mp3"))
        assertNull(matcher.match("01 Song.mp3"))
        assertNull(matcher.match("Missing.mp3"))
    }

    @Test
    fun uniqueNameAppendsCounter() {
        assertEquals("Road trip", M3uPaths.uniqueName("Road trip", listOf("Gym")))
        assertEquals("Road trip (2)", M3uPaths.uniqueName("Road trip", listOf("road TRIP")))
        assertEquals("Road trip (3)", M3uPaths.uniqueName("Road trip", listOf("Road trip", "Road Trip (2)")))
    }
}
