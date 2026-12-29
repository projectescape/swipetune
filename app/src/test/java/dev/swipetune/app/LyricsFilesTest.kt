package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class LyricsFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun files(write: (File, ByteArray) -> Unit = { file, bytes -> file.writeBytes(bytes) }) =
        LyricsFiles(temp.root.resolve("lyrics"), write)

    private fun LyricsFiles.put(uri: String, text: String) = directory.apply { mkdirs() }.resolve(lyricsFileName(uri)).writeText(text)

    private fun LyricsFiles.text(uri: String) = directory.resolve(lyricsFileName(uri)).takeIf(File::exists)?.readText()

    private fun LyricsFiles.leftovers() = directory.list().orEmpty().filterNot { it.matches(Regex("[0-9a-f]{64}\\.lrc")) }

    @Test fun movingOntoAnOccupiedTargetKeepsTheIncomingLyrics() {
        val lyrics = files()
        lyrics.put("1", "moved")
        lyrics.put("2", "stale")
        lyrics.move(mapOf("1" to "2"))
        // The verified match now lives at 2, so its lyrics win; before, they were deleted.
        assertEquals("moved", lyrics.text("2"))
        assertNull(lyrics.text("1"))
        assertTrue(lyrics.leftovers().isEmpty())
    }

    @Test fun aFailedWriteKeepsEverySource() {
        var writes = 0
        val lyrics = files { file, bytes -> if (++writes == 2) throw IOException("disk full") else file.writeBytes(bytes) }
        lyrics.put("1", "one")
        lyrics.put("2", "two")
        lyrics.put("3", "three")
        try {
            lyrics.move(mapOf("1" to "4", "2" to "5"))
            fail("The failed write was not reported")
        } catch (_: IOException) {
        }
        assertEquals("one", lyrics.text("1"))
        assertEquals("two", lyrics.text("2"))
        assertEquals("three", lyrics.text("3"))
        assertNull(lyrics.text("4"))
        assertNull(lyrics.text("5"))
        assertTrue(lyrics.leftovers().isEmpty())
    }

    @Test fun aFailedReplacementRestoresWhatWasAlreadyReplaced() {
        val lyrics = files()
        lyrics.put("1", "one")
        lyrics.put("2", "two")
        // A target that can't be replaced (a directory in its place) fails the commit part-way.
        lyrics.directory.resolve(lyricsFileName("9")).apply { mkdirs() }.resolve("x").writeText("x")
        try {
            lyrics.move(linkedMapOf("1" to "2", "2" to "9"))
            fail("The failed replacement was not reported")
        } catch (_: IOException) {
        }
        assertEquals("one", lyrics.text("1"))
        assertEquals("two", lyrics.text("2"))
        assertTrue(lyrics.leftovers().none { it.endsWith(".tmp") })
    }

    @Test fun swapsAndChainsMoveEveryFileOnce() {
        val lyrics = files()
        lyrics.put("1", "one")
        lyrics.put("2", "two")
        lyrics.put("3", "three")
        lyrics.move(mapOf("1" to "2", "2" to "1", "3" to "4"))
        assertEquals("two", lyrics.text("1"))
        assertEquals("one", lyrics.text("2"))
        assertNull(lyrics.text("3"))
        assertEquals("three", lyrics.text("4"))
    }

    @Test fun restoredLyricsMoveOnlyArchiveKeysAndKeepLocalFiles() {
        val lyrics = files()
        // This device: B at ID 1 has lyrics. The backup: A at ID 1 without lyrics, C at ID 3 with lyrics.
        lyrics.put("1", "B local")
        val stage = lyrics.stageRestore(mapOf(lyricsFileName("3") to "C archive".toByteArray(), "bad.txt" to byteArrayOf(1)))
        stage.publish()
        stage.finish()
        assertTrue(lyrics.hasRestored())
        // The post-restore scan matched A (1 -> 2) and C (3 -> 5).
        lyrics.applyRestored(mapOf("1" to "2", "3" to "5"))
        assertEquals("B local", lyrics.text("1"))
        assertNull(lyrics.text("2"))
        assertEquals("C archive", lyrics.text("5"))
        assertNull(lyrics.text("3"))
        assertFalse(lyrics.hasRestored())
    }

    @Test fun restoredLyricsReplaceTheTargetsLocalCopy() {
        val lyrics = files()
        lyrics.put("2", "local")
        lyrics.stageRestore(mapOf(lyricsFileName("1") to "archive".toByteArray())).apply { publish(); finish() }
        lyrics.applyRestored(mapOf("1" to "2"))
        assertEquals("archive", lyrics.text("2"))
    }

    @Test fun trustedRestoredLyricsKeepTheirKeys() {
        val lyrics = files()
        lyrics.put("2", "local")
        lyrics.stageRestore(mapOf(lyricsFileName("1") to "archive".toByteArray())).apply { publish(); finish() }
        lyrics.applyRestored(null)
        assertEquals("archive", lyrics.text("1"))
        assertEquals("local", lyrics.text("2"))
    }

    @Test fun aRolledBackRestoreKeepsThePreviousPendingLyrics() {
        val lyrics = files()
        lyrics.stageRestore(mapOf(lyricsFileName("1") to "first".toByteArray())).apply { publish(); finish() }
        val second = lyrics.stageRestore(mapOf(lyricsFileName("1") to "second".toByteArray()))
        second.publish()
        second.rollback()
        second.finish()
        lyrics.applyRestored(null)
        assertEquals("first", lyrics.text("1"))
        assertEquals(listOf("lyrics"), temp.root.list().orEmpty().toList())
    }
}
