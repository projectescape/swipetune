package dev.swipetune.app

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecordingTest {
    private val id = "11111111-2222-4333-8444-555555555555"

    @Test fun sameAlbumWinsOnlyWhenTheSpotifySearchUsedARecordingCode() {
        val collection = SpotifyTrack("spotify:track:c", "Intro", "Artist", "Hits")
        val album = collection.copy(uri = "spotify:track:a", album = "Day Light")
        val tracks = listOf(collection, album)
        assertEquals(listOf(album, collection), CatalogMatches(tracks, "ZZZZZ2600001").forAlbum("Day-Light"))
        assertEquals(tracks, CatalogMatches(tracks).forAlbum("Day-Light"))
    }

    @Test fun fingerprintResultsIncludeAlbumChoicesAndRecordingCodes() {
        val group = "11111111-2222-4333-8444-666666666666"
        val response = JSONObject("""{"results":[{"score":0.97,"recordings":[
            {"id":"$id","title":"Overture","duration":163.75,"artists":[{"name":"Juniper"}],
             "isrcs":["zz-zzz-26-00001","ZZZZZ2600001","n/a"],
             "releasegroups":[{"id":"$id","title":"Festival","secondarytypes":["Compilation"]},
             {"id":"$group","title":"Full Moon"},{"id":"broken","title":"No image"}]},
            {"id":"bad","title":"Unlinked"}]}]}""")
        val hit = LibraryMetadata.audioMatches(response).recordings.single()
        assertEquals(163750L, hit.duration)
        assertEquals("Juniper", hit.artist)
        assertEquals(listOf("ZZZZZ2600001"), hit.isrcs)
        assertEquals(CoverSource(group, "Full Moon", true), hit.exampleAlbum("Unknown album"))
        assertEquals(id, hit.exampleAlbum("festival")!!.id)
        assertEquals(2, hit.albums.size)
    }

    @Test fun selectedVersionOverridesStaleFileIdsThroughSaveAndRestore() = runTest {
        val data = JSONArray("""[{"id":"$id","title":"Overture","artist-credit":[{"name":"Juniper"}],
          "isrcs":["ZZZZZ2600001"],"releases":[{"release-group":{"id":"$id","title":"Moon"}}]}]""")
        val selected = LibraryMetadata.recordings(data).single()
        assertEquals("Moon", selected.exampleAlbum("Moon")?.title)
        val original = SongRef("test", "wrong.mp3", artist = "Old artist")
        val tags = AudioEvidence("test", "v1", 100, "mpeg", 0, 0, 0, "XXYYY2600999", "11111111-2222-4333-8444-666666666666", 0)
        val call = original.identity(tags).using(selected)
        assertEquals("Overture Juniper", call.query)
        val edit = SongEdit("v1", original.title, original.artist, original.album, 0, 0, id, null, selected.isrcs)
        val saved = original.copy(title = selected.title, artist = selected.artist, edit = SongEdit.read(JSONObject(edit.json().toString())))
        assertEquals(call, saved.identity(tags))
        assertEquals(listOf("XXYYY2600999"), saved.original().identity(tags).isrcs)
        assertTrue(SongEdit.read(edit.json().apply { remove("isrcs") }).isrcs.isEmpty())
        val api = object : RecordingCatalog<String> {
            override suspend fun byIsrc(code: String) = listOf(code)
            override suspend fun search(query: String) = listOf(query)
        }
        assertEquals("ZZZZZ2600001", api.matches(saved.identity(tags)).code)
        assertEquals(listOf("manual"), api.matches(call,"manual").choices)
    }

    @Test fun preferEmbeddedCodeAndRespectEditedQueries() = runTest {
        val calls = mutableListOf<String>()
        val catalog = object : RecordingCatalog<String> {
            override suspend fun byIsrc(code: String): List<String> {
                calls += code
                return if (code.endsWith("1")) listOf("one", "two") else emptyList()
            }
            override suspend fun search(query: String) = listOf(query.also { calls += it })
        }
        val ref = RecordingIdentity("Song", "Artist", "Album", 120000, listOf("bad", "zz-zzz-26-00001"))
        assertEquals(listOf("one", "two"), catalog.matches(ref).choices)
        assertEquals(listOf("ZZZZZ2600001"), calls)
        assertEquals(listOf("Manual"), catalog.matches(ref, "Manual").choices)
        assertEquals(listOf("Song Artist"), catalog.matches(ref.copy(isrcs = listOf("ZZZZZ2600002"))).choices)
        assertTrue(catalog.matches(ref, stillOpen = { false }).choices.isEmpty())
        assertEquals(listOf("ZZZZZ2600001", "Manual", "ZZZZZ2600002", "Song Artist"), calls)
    }

    @Test fun distinguishRecordingsFromReleasesAndTrackPositions() {
        val rows = JSONArray("""[{"id":"$id","title":"Title","artist-credit":[{"name":"One","joinphrase":" & "},{"name":"Two"}]}]""")
        assertEquals("One & Two", LibraryMetadata.recordings(rows).single().artist)
        val release = JSONObject("""{"media":[{"position":2,"tracks":[{"position":5,"recording":{"id":"$id"}},{"position":6,"recording":{"id":"other"}}]}]}""")
        val entry = LibraryMetadata.positions(release, id, Edition(id, "Album", "JP")).single()
        assertEquals(5, entry.track)
        assertEquals(2, entry.disc)
        val matches = JSONObject("""{"results":[{"recordings":[{"id":"$id"}]},{"recordings":[{"id":"$id"},{"id":"bad"}]}]}""")
        assertEquals(mapOf(id to 0.0), LibraryMetadata.acoustScores(matches))
    }

    @Test fun aRecordingKeepsItsStrongestFingerprintAndTheOrderOfTies() {
        val other = "55555555-2222-4333-8444-555555555555"
        val matches = JSONObject("""{"results":[
            {"score":0.75,"recordings":[{"id":"$id"}]},
            {"score":0.98,"recordings":[{"id":"$other"},{"id":"$id"}]}
        ]}""")
        val scores = LibraryMetadata.acoustScores(matches)
        assertEquals(listOf(other, id), scores.keys.toList())
        assertEquals(0.98, scores.getValue(id), 0.00001)
    }

    @Test fun metadataBreaksAudioTiesWithoutOverrulingAStrongerFingerprint() {
        val song = RecordingIdentity(" Echo (ft. River)", "Oak", "Home", 180000)
        val wrong = MusicRecording("a", "Echo", "Oakland", 180000, "")
        val remix = MusicRecording("b", "Echo", "Oak feat. River", 181500, "mix")
        val original = MusicRecording("c", "Echo", "Oak featuring River", 180100, "")
        val choices = listOf(wrong, remix, original)
        val tied = choices.associate { it.id to 0.95 }
        assertEquals(listOf(original, remix, wrong), LibraryMetadata.rankRecordings(choices, tied, song))
        assertEquals(wrong, LibraryMetadata.rankRecordings(choices, tied + ("a" to 0.97), song).first())
        assertEquals(remix, LibraryMetadata.rankRecordings(choices, tied, song.copy(recordings = listOf("b"))).first())
    }

    @Test fun editionsPreferTheCurrentAlbumAndKeepAllAlternatives() {
        val compilation = Edition("a", "Various", "CD")
        val digital = Edition("b", "Day Light", "Digital")
        val disc = Edition("c", "Day-Light", "CD")
        val choices = listOf(compilation, digital, disc)
        assertEquals(listOf(digital, disc, compilation), LibraryMetadata.rankEditions(choices, " day light "))
        assertEquals(choices, LibraryMetadata.rankEditions(choices, "Unknown album"))
    }
}
