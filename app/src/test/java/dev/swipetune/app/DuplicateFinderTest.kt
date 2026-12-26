package dev.swipetune.app

import org.junit.Assert.*
import org.junit.Test

class DuplicateFinderTest {
    private val a = SongRef("a", "foo.mp3", "सवेरा", "कलाकार", durationMs = 121990)
    private val b = a.copy(uri = "b", fileName = "bar.flac", durationMs = 122001)
    private val first = AudioEvidence("a", "test", 1000, "audio/mpeg", 192, 44100, 2, "", "", a.durationMs)
    private val second = first.copy(uri = "b", durationMs = b.durationMs)
    private fun compare(song: SongRef = b, y: AudioEvidence = second, overlap: Int? = null, exact: Boolean = false) =
        DuplicateFinder.compare(a, song, first, y, exact, overlap)

    @Test fun multilingualTagsAndBucketEdges() {
        assertEquals(MatchKind.TAGS, compare()?.kind)
        assertNull(compare(b.copy(title = "अनजान")))
        assertNull(compare(b.copy(artist = "गायक")))
        assertNull(compare(b.copy(title = a.title + " (Remaster)")))
        assertEquals(musicKey("Café"), musicKey("CAFE\u0301"))
        assertNotEquals(musicKey("किताब"), musicKey("कतब"))
        assertNull(compare(y = second.copy(durationMs = 180000)))
    }

    @Test fun strongEvidenceBeatsNamesButProtectsEditions() {
        assertEquals(MatchKind.EXACT, compare(b.copy(title = "Something else"), exact = true)?.kind)
        assertEquals(MatchKind.AUDIO, compare(b.copy(title = "Something else"), overlap = 99)?.kind)
        assertEquals(MatchKind.VERSION, compare(b.copy(title = "Track (Radio Edit)"), overlap = 99)?.kind)
        assertNull(compare(overlap = 15))
        assertEquals(MatchKind.VERSION, compare(overlap = 89)?.kind)
    }

    @Test fun recommendationsDependOnMeasuredCodecAndLayout() {
        assertNull(compare(overlap = 99)?.recommended)
        assertEquals("b", compare(y = second.copy(codec = "audio/flac"), overlap = 99)?.recommended)
        assertNull(compare(y = second.copy(codec = "audio/flac", channels = 1), overlap = 99)?.recommended)
        assertNull(compare(y = second.copy(codec = "audio/flac"))?.recommended)
    }

    @Test fun restoredEditsRequireUnchangedFile() {
        val original = a.copy(trackNumber = 4)
        val edit = SongEdit("v1", original.title, original.artist, original.album, 4, 0, null, null)
        val corrected = original.copy(title = "New title", trackNumber = 1, edit = SongEdit.read(edit.json()))
        assertEquals(corrected, original.withEditsFrom(corrected, "v1"))
        assertEquals(original, original.withEditsFrom(corrected, "v2"))
        assertEquals(original, corrected.original())
        assertEquals(b, b.withEditsFrom(corrected, "v1"))
    }

    @Test fun slidingWindowMatchesExhaustivePairSelectionExactlyOnce() {
        val random = kotlin.random.Random(23)
        val rows = List(100) { i ->
            first.copy(uri = "song:$i", bytes = random.nextLong(5), durationMs = when (i % 5) {
                0 -> 0L
                1 -> 10_000L
                2 -> 13_500L
                3 -> 13_501L
                else -> random.nextLong(60_000L)
            })
        }.sortedBy { it.durationMs }
        val window = ComparisonWindow()
        val evicted = mutableSetOf<String>()
        for ((i, row) in rows.withIndex()) {
            val expected = rows.take(i).filter {
                it.bytes == row.bytes || it.durationMs > 0 && row.durationMs - it.durationMs <= 3500
            }
            val actual = window.add(row) { evicted.add(it) }
            assertEquals(expected.toSet(), actual.toSet())
            assertEquals(expected.size, actual.size)
        }
        assertTrue("Old fingerprints are released", evicted.isNotEmpty())
    }
}
