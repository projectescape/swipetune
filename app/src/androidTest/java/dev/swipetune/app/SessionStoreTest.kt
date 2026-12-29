package dev.swipetune.app

import android.app.Application
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class SessionStoreTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefix = "test-" + System.nanoTime()
    private val dir = File(app.cacheDir, prefix).apply { mkdirs() }
    private val context = object : ContextWrapper(app) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefix + name, mode)
    }
    private lateinit var database: SwipeTuneDatabase

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(app, SwipeTuneDatabase::class.java).build()
    }

    @After fun close() {
        database.close()
        dir.deleteRecursively()
        app.deleteSharedPreferences(prefix + "appearance")
    }

    private val json = """
        {"folderUri":"","songs":[
           {"uri":"u1","fileName":"one.mp3","title":"Edited","artist":"A","album":"Al","albumArtist":"VA","folderName":"Rock",
            "durationMs":1000,"edit":{"stamp":"s1","title":"One","artist":"A","album":"Al","track":0,"disc":0}},
           {"uri":"u2","fileName":"two.mp3"}],
         "decisions":{"u1":"KEPT","u2":"REJECTED","gone":"REJECTED"},
         "swipeOrder":["u1","u2"],"swipeCursor":2,"history":[{"uri":"u1","decision":"KEPT"},{"uri":"u2","decision":"REJECTED"}],
         "favorites":["u1","gone"],
         "playlists":[{"id":"p","name":"Mix","songs":["gone","u1","u1"]}],
         "themeMode":"DARK","mediaStoreVersion":"ms-1"}
    """.trimIndent()

    @Test fun legacyJsonIsImportedOnceAndKept() = runBlocking {
        // A v1 scan already indexed u1 with file details the JSON doesn't know about.
        database.libraryDao().upsertTracks(listOf(
            SongRef("u1", "one.mp3", title = "One", artist = "A", album = "Al", folderName = "Rock").toEntity("media_store", 1)
                .copy(folderPath = "Music/Rock", sizeBytes = 42),
            SongRef("stale", "stale.mp3").toEntity("legacy", 1),
        ))
        File(dir, SessionStore.LEGACY_FILE).writeText(json)

        val loaded = SessionStore(context, database).load()
        // u1's real folder path comes from the earlier scan; the v1 JSON never stored paths.
        val expected = parsePersistedState(json).let { state ->
            state.copy(songs = state.songs.map { if (it.uri == "u1") it.copy(folderPath = "Music/Rock") else it })
        }
        assertEquals(expected.songs.toSet(), loaded.songs.toSet())
        assertEquals(expected.copy(songs = loaded.songs), loaded)
        assertFalse(File(dir, SessionStore.LEGACY_FILE).exists())
        assertTrue(File(dir, SessionStore.MIGRATED_FILE).exists())

        val dao = database.libraryDao()
        val row = dao.presentTracks().first { it.uri == "u1" }
        assertEquals("Music/Rock", row.folderPath)
        assertEquals(42, row.sizeBytes)
        // The scanned row of a song the JSON no longer listed is no longer offered to Android Auto.
        assertEquals(setOf("u1", "u2"), dao.presentUris().toSet())
        // u2 is rejected, so only u1 is browsable.
        assertEquals(listOf("u1"), dao.tracks(10, 0).map(TrackEntity::uri))

        // A newer JSON appearing later (e.g. restored by Auto Backup alongside this DB) is ignored.
        File(dir, SessionStore.LEGACY_FILE).writeText("""{"songs":[],"decisions":{}}""")
        assertEquals(loaded, SessionStore(context, database).load().copy(songs = loaded.songs))
    }

    @Test fun actionsAreStoredAndReloaded() = runBlocking {
        val store = SessionStore(context, database)
        val songs = List(50) { SongRef("content://media/external/audio/media/$it", "Song $it.mp3") }
        val empty = store.load()
        val library = empty.copy(songs = songs, swipeOrder = songs.map(SongRef::uri), mediaStoreVersion = "v")
        store.write(empty, library)
        val swiped = ReviewQueue.applyDecision(ReviewQueue.applyDecision(library, ReviewDecision.KEPT), ReviewDecision.REJECTED)
        store.write(library, swiped)
        val undone = ReviewQueue.undo(swiped)
        store.write(swiped, undone)
        val favorite = undone.copy(favorites = setOf(songs[9].uri), playlists = listOf(UserPlaylist("p", "Mix", listOf(songs[3].uri))))
        store.write(undone, favorite)
        val reloaded = SessionStore(context, database).load()
        assertEquals(favorite.copy(songs = reloaded.songs), reloaded)
        assertEquals(songs.toSet(), reloaded.songs.toSet())

        // Deleting in-app takes the file out of Android Auto immediately, without waiting for a rescan.
        val deleted = favorite.copy(songs = songs.drop(1), swipeOrder = favorite.swipeOrder.drop(1), swipeCursor = 0,
            history = emptyList(), decisions = emptyMap())
        store.write(favorite, deleted)
        assertNull(database.libraryDao().track(songs[0].uri))
        assertNotNull(database.libraryDao().track(songs[1].uri))
        val afterDelete = SessionStore(context, database).load()
        assertEquals(deleted.copy(songs = afterDelete.songs), afterDelete)
        assertEquals(songs.drop(1).toSet(), afterDelete.songs.toSet())
    }

    @Test fun missingSongsAreStoredExactly() = runBlocking {
        val store = SessionStore(context, database)
        val empty = store.load()
        val here = SongRef("u1", "one.mp3")
        val away = SongRef("u2", "two.mp3", title = "Two", artist = "B", durationMs = 5_000)
        val library = empty.copy(songs = listOf(here, away), decisions = mapOf(away.uri to ReviewDecision.REJECTED), mediaStoreVersion = "v")
        store.write(empty, library)
        // A scan no longer finds u2: its row stays, marked missing, and keeps its details for the rejection.
        val absent = reconcileLibrary(library, listOf(here), null, "v")
        assertEquals(listOf(away), absent.missingSongs)
        store.write(library, absent)
        val reloaded = SessionStore(context, database).load()
        assertEquals(absent.copy(songs = reloaded.songs), reloaded)
        assertNull(database.libraryDao().track(away.uri))

        // Details stop being kept when the state drops them, even though the row is still there.
        val dropped = reloaded.copy(missingSongs = emptyList())
        store.write(reloaded, dropped)
        assertEquals(emptyList<SongRef>(), SessionStore(context, database).load().missingSongs)

        // A placeholder row is created for an absent song Room never indexed.
        val restored = dropped.copy(missingSongs = listOf(SongRef("u3", "three.mp3")), decisions = dropped.decisions + ("u3" to ReviewDecision.KEPT))
        store.write(dropped, restored)
        assertEquals(listOf("u3"), SessionStore(context, database).load().missingSongs.map(SongRef::uri))
        assertNull(database.libraryDao().track("u3"))
    }

    @Test fun corruptJsonKeepsWhatRoomHas() = runBlocking {
        database.libraryDao().upsertTracks(listOf(SongRef("u1", "one.mp3").toEntity("media_store", 1)))
        File(dir, SessionStore.LEGACY_FILE).writeText("{\"songs\": [")
        val store = SessionStore(context, database)
        val loaded = store.load()
        assertEquals(listOf("u1"), loaded.songs.map(SongRef::uri))
        assertNotNull(store.recoveryNotice)
        assertTrue(dir.listFiles().orEmpty().any { it.name.startsWith("swipetune-state.corrupt-") })
    }

    @Test fun structurallyDamagedJsonKeepsWhatRoomHas() = runBlocking {
        // Parseable, but not library state: importing it would diff Room down to nothing.
        listOf("{}", """{"songs":[{"fileName":"x.mp3"}],"decisions":{}}""", """{"songs":[],"decisions":{},"favorites":"u1"}""")
            .forEachIndexed { index, damaged ->
                val database = Room.inMemoryDatabaseBuilder(app, SwipeTuneDatabase::class.java).build()
                try {
                    val dao = database.libraryDao()
                    dao.upsertTracks(listOf(SongRef("u1", "one.mp3").toEntity("media_store", 1)))
                    dao.putFavorites(listOf(FavoriteEntity("u1", 1)))
                    dir.listFiles().orEmpty().forEach(File::delete)
                    File(dir, SessionStore.LEGACY_FILE).writeText(damaged)
                    val store = SessionStore(context, database)
                    val loaded = store.load()
                    assertEquals("case $index", listOf("u1"), loaded.songs.map(SongRef::uri))
                    assertEquals("case $index", setOf("u1"), loaded.favorites)
                    assertNotNull("case $index", store.recoveryNotice)
                    assertTrue("case $index", dir.listFiles().orEmpty().any { it.name.startsWith("swipetune-state.corrupt-") })
                    assertFalse("case $index", File(dir, SessionStore.MIGRATED_FILE).exists())
                } finally {
                    database.close()
                }
            }
    }

    @Test fun validEmptyLegacyLibraryStillMigrates() = runBlocking {
        val dao = database.libraryDao()
        dao.upsertTracks(listOf(SongRef("u1", "one.mp3").toEntity("media_store", 1)))
        dao.putFavorites(listOf(FavoriteEntity("u1", 1)))
        File(dir, SessionStore.LEGACY_FILE).writeText("""{"songs":[],"decisions":{}}""")
        val loaded = SessionStore(context, database).load()
        // The file is the source of truth: an empty library really is empty.
        assertEquals(emptyList<SongRef>(), loaded.songs)
        assertEquals(emptySet<String>(), loaded.favorites)
        assertTrue(File(dir, SessionStore.MIGRATED_FILE).exists())
        assertFalse(dir.listFiles().orEmpty().any { it.name.startsWith("swipetune-state.corrupt-") })
    }
}
