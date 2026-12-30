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
    fun ranksDuplicateNamesByTrailingFolders() {
        val library = listOf(
            SongRef("content://media/1", "01.mp3"),
            SongRef("content://media/2", "01.mp3"),
            SongRef("content://media/3", "02.mp3"),
            SongRef("content://media/4", "02.mp3"),
        )
        val matcher = M3uMatcher(
            library,
            mapOf(
                "content://media/1" to "Music/Artist/Album/01.mp3",
                "content://media/2" to "Music/Other/Album/01.mp3",
                "content://media/3" to "Music/A/Album/02.mp3",
                "content://media/4" to "Backup/A/Album/02.mp3",
            ),
        )
        // Different root folder: the longest run of matching parents still picks one track.
        assertEquals("content://media/1", matcher.match("D:/Collection/Artist/Album/01.mp3"))
        assertEquals("content://media/2", matcher.match("Other/Album/01.mp3"))
        // Tie on the longest run.
        assertNull(matcher.match("D:/Collection/Album/01.mp3"))
        assertNull(matcher.match("Collection/A/Album/02.mp3"))
        // A shared file name with no common parent folder.
        assertNull(matcher.match("Elsewhere/01.mp3"))
        assertEquals("content://media/4", matcher.match("/storage/emulated/0/Backup/A/Album/02.mp3"))
    }

    @Test
    fun entriesDropByteOrderMarkAndComments() {
        val lines = listOf("\uFEFF#EXTM3U", "#EXTINF:1,A - B", "  Music/a.mp3  ", "", "# note")
        assertEquals(listOf("Music/a.mp3"), M3uPaths.entries(lines))
        assertEquals(listOf("Music/a.mp3"), M3uPaths.entries(listOf("\uFEFFMusic/a.mp3")))
    }

    @Test
    fun documentLocationReadsVolumeAndPath() {
        assertEquals(M3uPaths.Location("primary", "Playlists/Mix.m3u8"), M3uPaths.documentLocation("primary:Playlists/Mix.m3u8"))
        assertEquals(M3uPaths.Location("1a2b-3c4d", "Music/a.mp3"), M3uPaths.documentLocation("1A2B-3C4D:Music/a.mp3"))
        assertEquals(M3uPaths.Location("primary", "Documents/Mix.m3u8"), M3uPaths.documentLocation("home:Mix.m3u8"))
        assertEquals(
            M3uPaths.Location("primary", "Download/Mix.m3u8"),
            M3uPaths.documentLocation("raw:/storage/emulated/0/Download/Mix.m3u8"),
        )
        assertNull(M3uPaths.documentLocation("msf:42"))
        assertEquals("primary", M3uPaths.mediaStoreVolume("external_primary"))
        assertEquals("1a2b-3c4d", M3uPaths.mediaStoreVolume("1a2b-3c4d"))
    }

    @Test
    fun exportPathsAreRelativeToThePlaylistFolder() {
        val song = M3uPaths.Location("primary", "Music/Album/01 Song.mp3")
        fun at(path: String, volume: String = "primary") = M3uPaths.relativeTo(song, M3uPaths.Location(volume, path))
        // Same folder.
        assertEquals("01 Song.mp3", at("Music/Album/Mix.m3u8"))
        // Sibling folder, as in the review: Playlists/ beside Music/.
        assertEquals("../Music/Album/01 Song.mp3", at("Playlists/Mix.m3u8"))
        // Nested deeper, at the root, and in a parent of the track.
        assertEquals("../../Music/Album/01 Song.mp3", at("Playlists/Road/Mix.m3u8"))
        assertEquals("Music/Album/01 Song.mp3", at("Mix.m3u8"))
        assertEquals("Album/01 Song.mp3", at("music/Mix.m3u8"))
        // Different volume: the caller falls back to a storage-root path.
        assertNull(at("Playlists/Mix.m3u8", "1a2b-3c4d"))
    }

    @Test
    fun importResolvesEntriesAgainstThePlaylistFolder() {
        val playlist = M3uPaths.Location("primary", "Playlists/Mix.m3u8")
        assertEquals("Music/Album/01 Song.mp3", M3uPaths.resolve("../Music/Album/01 Song.mp3", playlist))
        assertEquals("Playlists/a.mp3", M3uPaths.resolve("./a.mp3", playlist))
        assertEquals("Music/a.mp3", M3uPaths.resolve("..\\Music\\a.mp3", playlist))
        // Past the root, absolute, foreign, or unknown location: leave it to suffix matching.
        assertNull(M3uPaths.resolve("../../Music/a.mp3", playlist))
        assertNull(M3uPaths.resolve("/storage/emulated/0/Music/a.mp3", playlist))
        assertNull(M3uPaths.resolve("C:\\Music\\a.mp3", playlist))
        assertNull(M3uPaths.resolve("../Music/a.mp3", null))
        // Both export styles reach the same track through the matcher.
        assertEquals("content://media/1", M3uPaths.resolve("../Music/Album A/01 Song.mp3", playlist)?.let(matcher::match))
        assertEquals("content://media/1", M3uPaths.resolve("Music/Album A/01 Song.mp3", playlist)?.let(matcher::match))
    }

    @Test
    fun hashPrefixedFileNamesSurviveExportAndImport() {
        val library = listOf(SongRef("content://media/1", "#1.mp3"), SongRef("content://media/2", "Other.mp3"))
        val matcher = M3uMatcher(library, mapOf("content://media/1" to "Music/#1.mp3", "content://media/2" to "Music/Other.mp3"))
        val playlist = M3uPaths.Location("primary", "Music/mix.m3u8")
        val relative = M3uPaths.relativeTo(M3uPaths.Location("primary", "Music/#1.mp3"), playlist)!!
        // Relative path and the bare file name fallback both get the "./" guard.
        val text = M3uPaths.body(listOf("1,A - #1" to relative, "1,A - #1" to "#1.mp3", "1,B - Other" to "Other.mp3"), false)
        val lines = text.lines()
        assertEquals(listOf("./#1.mp3", "./#1.mp3", "Other.mp3"), M3uPaths.entries(lines))
        assertEquals(
            listOf("content://media/1", "content://media/1", "content://media/2"),
            M3uPaths.resolveEntries(lines) { matcher.matchRelative(it, playlist) },
        )
        // Real comment lines are still skipped.
        assertEquals(listOf("#EXTM3U", "#EXTINF:1,A - #1"), lines.take(2))
        assertEquals("Other.mp3", M3uPaths.entryLine("Other.mp3"))
    }

    @Test
    fun importKeepsRepeatsInOrder() {
        val playlist = M3uPaths.Location("primary", "Playlists/Mix.m3u8")
        val a = "../Music/Album A/01 Song.mp3"
        val b = "../Music/Unique.flac"
        val text = M3uPaths.body(listOf("1,A" to a, "1,B" to b, "1,A" to a), false)
        assertEquals(
            listOf("content://media/1", "content://media/3", "content://media/1"),
            M3uPaths.resolveEntries(text.lines()) { matcher.matchRelative(it, playlist) },
        )
    }

    @Test
    fun uniqueNameAppendsCounter() {
        assertEquals("Road trip", M3uPaths.uniqueName("Road trip", listOf("Gym")))
        assertEquals("Road trip (2)", M3uPaths.uniqueName("Road trip", listOf("road TRIP")))
        assertEquals("Road trip (3)", M3uPaths.uniqueName("Road trip", listOf("Road trip", "Road Trip (2)")))
    }
}
