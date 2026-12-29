package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsParserTest {
    @Test fun repeatedTimestampsProduceOneLineEach() {
        val lines = parseLrc("[00:10.00][01:20.50]Chorus\n[00:05.00]Verse")
        assertEquals(listOf(5_000L to "Verse", 10_000L to "Chorus", 80_500L to "Chorus"), lines.map { it.timestampMs to it.text })
    }

    @Test fun idTagsAreNotLyrics() {
        val lines = parseLrc("[ar:Artist]\n[ti:Title]\n[length: 03:20]\n[00:01.00]Hello")
        assertEquals(listOf("Hello"), lines.map { it.text })
    }

    @Test fun everyStandardIdTagIsHidden() {
        listOf("ar", "al", "ti", "au", "lr", "length", "by", "offset", "re", "tool", "ve", "version", "la", "#", "AR", "Ti").forEach { tag ->
            assertEquals(tag, listOf("Hello"), parseLrc("[$tag: value]\n[00:01.00]Hello").map { it.text })
        }
    }

    @Test fun bracketedHeadingsStayVisible() {
        assertEquals(listOf("[Verse: Singer A]", "Words"), parseLrc("[Verse: Singer A]\nWords").map { it.text })
        assertEquals(listOf("[Chorus: All]", "La la"), parseLrc("[00:01.00][Chorus: All]\n[00:02.00]La la").map { it.text })
    }

    @Test fun offsetShiftsTimestamps() {
        assertEquals(listOf(500L, 0L), parseLrc("[offset:+500]\n[00:01.00]A\n[00:00.20]B").sortedByDescending { it.timestampMs }.map { it.timestampMs })
        assertEquals(1_250L, parseLrc("[offset:-250]\n[00:01.00]A").single().timestampMs)
    }

    @Test fun plainLinesKeepTheirText() {
        assertEquals(listOf<Long?>(null), parseLrc("Just words").map { it.timestampMs })
    }
}
