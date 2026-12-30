package dev.swipetune.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PersistedStateParseTest {
    private val song = """{"uri":"content://a","fileName":"a.mp3"}"""
    private fun state(extra: String = "", songs: String = "[$song]", decisions: String = """{"content://a":"KEPT"}""") =
        """{"songs":$songs,"decisions":$decisions$extra}"""

    private fun assertRejected(json: String) {
        assertThrows(IllegalArgumentException::class.java) { parsePersistedState(json, strict = true) }
    }

    @Test fun strictAcceptsAWellFormedExport() {
        val parsed = parsePersistedState(
            state(""","history":[{"uri":"content://a","decision":"KEPT"}],"swipeOrder":["content://a"],""" +
                """"favorites":["content://a"],"playlists":[{"id":"p","name":"Mix","songs":["content://a"]}]"""),
            strict = true,
        )
        assertEquals(listOf("content://a"), parsed.songs.map(SongRef::uri))
        assertEquals(setOf("content://a"), parsed.favorites)
        assertEquals("Mix", parsed.playlists.single().name)
    }

    @Test fun strictAcceptsOlderExportsWithoutOptionalSections() {
        assertEquals(1, parsePersistedState(state(), strict = true).songs.size)
    }

    @Test fun strictRejectsTheReviewersExample() = assertRejected("""{"songs":[null,{}],"decisions":{"x":"INVALID"}}""")

    @Test fun strictRejectsMissingContainers() {
        assertRejected("{}")
        assertRejected("""{"songs":[]}""")
        assertRejected("""{"decisions":{}}""")
    }

    @Test fun strictRejectsMalformedSongRows() {
        assertRejected(state(songs = "[null]"))
        assertRejected(state(songs = """["content://a"]"""))
        assertRejected(state(songs = "[{}]"))
        assertRejected(state(songs = """[{"uri":"","fileName":"a.mp3"}]"""))
        assertRejected(state(songs = """[{"uri":7,"fileName":"a.mp3"}]"""))
        assertRejected(state(songs = """[{"uri":"content://a"}]"""))
    }

    @Test fun strictRejectsInvalidDecisions() {
        assertRejected(state(decisions = """{"content://a":"INVALID"}"""))
        assertRejected(state(decisions = """{"content://a":1}"""))
        assertRejected(state(decisions = """{"":"KEPT"}"""))
    }

    @Test fun strictRejectsMalformedHistory() {
        assertRejected(state(""","history":[null]"""))
        assertRejected(state(""","history":[{"uri":"content://a"}]"""))
        assertRejected(state(""","history":[{"uri":"","decision":"KEPT"}]"""))
        assertRejected(state(""","history":{}"""))
    }

    @Test fun strictRejectsMalformedFavoritesAndQueue() {
        assertRejected(state(""","favorites":[1]"""))
        assertRejected(state(""","favorites":[""]"""))
        assertRejected(state(""","favorites":"content://a""""))
        assertRejected(state(""","swipeOrder":[null]"""))
    }

    @Test fun strictRejectsMalformedPlaylists() {
        assertRejected(state(""","playlists":[null]"""))
        assertRejected(state(""","playlists":[{"name":"Mix"}]"""))
        assertRejected(state(""","playlists":[{"id":"p"}]"""))
        assertRejected(state(""","playlists":[{"id":"p","name":"Mix","songs":[3]}]"""))
    }

    @Test fun normalLoadStaysTolerant() {
        val parsed = parsePersistedState(
            """{"songs":[null,{},$song],"decisions":{"x":"INVALID","content://a":"KEPT"},"favorites":[1,"content://a"],""" +
                """"playlists":[{"name":"no id"}]}""",
        )
        assertEquals(listOf("content://a"), parsed.songs.map(SongRef::uri))
        assertEquals(mapOf("content://a" to ReviewDecision.KEPT), parsed.decisions)
        assertEquals(emptyList<UserPlaylist>(), parsed.playlists)
    }
}

class MissingSongsStrictParseTest {
    @org.junit.Test fun damagedMissingSongsAreRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            parsePersistedState("""{"songs":[],"decisions":{},"missingSongs":[null]}""", strict = true)
        }
    }

    @org.junit.Test fun missingSongsRoundTripThroughStrictParse() {
        val state = parsePersistedState(
            """{"songs":[],"decisions":{"u":"REJECTED"},"missingSongs":[{"uri":"u","fileName":"a.mp3"}]}""", strict = true,
        )
        org.junit.Assert.assertEquals(listOf("u"), state.missingSongs.map { it.uri })
    }
}
