package dev.swipetune.app

import android.app.Application
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * A song rejected in Review was absent when the shipped (v1) database was migrated and its JSON
 * state imported. When it is scanned again, the rejection must follow the same file, and only it:
 * a different file that now has the URI must never inherit a rejection, which can delete it.
 */
class AbsentRejectionReturnTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefix = "absent-test-" + System.nanoTime()
    private val dir = File(app.cacheDir, prefix).apply { mkdirs() }
    private val context = object : ContextWrapper(app) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefix + name, mode)
    }
    private val name = "$prefix.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SwipeTuneDatabase::class.java)

    private val present = "content://media/external/audio/media/1"
    private val absent = "content://media/external/audio/media/2"
    private val rejected = SongRef(absent, "Alpha.mp3", title = "Alpha", artist = "Band", album = "First", durationMs = 200_000)

    private lateinit var database: SwipeTuneDatabase

    @Before fun migrateAndImport() {
        helper.createDatabase(name, 1).use { db ->
            // A v1 scan saw the present song. The absent one's old row is stale and holds nothing useful.
            db.execSQL(v1Track(present, "One", missing = 0))
            db.execSQL(v1Track(absent, "Stale", missing = 1))
            db.execSQL("INSERT INTO review_decisions VALUES ('$absent', 'REJECTED', 8)")
        }
        // The JSON state written by a build with the remap fixes: the absent song's details are kept.
        File(dir, SessionStore.LEGACY_FILE).writeText(
            encodePersistedState(
                PersistedState(
                    songs = listOf(SongRef(present, "One.mp3", title = "One", artist = "Band")),
                    missingSongs = listOf(rejected),
                    decisions = mapOf(present to ReviewDecision.KEPT, absent to ReviewDecision.REJECTED),
                    favorites = setOf(absent),
                    mediaStoreVersion = "ms-1",
                ),
            ),
        )
        database = Room.databaseBuilder(app, SwipeTuneDatabase::class.java, name).addMigrations(MIGRATION_1_2).build()
    }

    @After fun close() {
        database.close()
        app.deleteDatabase(name)
        dir.deleteRecursively()
        app.deleteSharedPreferences(prefix + "appearance")
    }

    private fun v1Track(uri: String, title: String, missing: Int) =
        "INSERT INTO tracks (uri, source, fileName, title, titleSort, artistDisplay, albumTitle, albumKey, folderName, folderPath, " +
            "durationMs, trackNumber, discNumber, year, genreDisplay, codec, bitrate, sampleRate, sizeBytes, dateModifiedMs, " +
            "lastIndexedMs, missing) VALUES ('$uri', 'media_store', '$title.mp3', '$title', '${title.lowercase()}', 'Someone', " +
            "'Album', 'album|', 'Music', 'Music', 1000, 1, 1, 0, '', '', 0, 0, 10, 20, 5, $missing)"

    /** Imports, then reloads with a new store, as the next launch would. */
    private suspend fun imported(): PersistedState {
        SessionStore(context, database).load()
        return SessionStore(context, database).load()
    }

    /** A scan merged and saved the way MusicViewModel does it, then read back. */
    private suspend fun scanned(saved: PersistedState, songs: List<SongRef>, version: String): PersistedState {
        val store = SessionStore(context, database)
        store.write(saved, reconcileLibrary(saved, songs, null, version))
        return SessionStore(context, database).load()
    }

    private val presentSong = SongRef(present, "One.mp3", title = "One", artist = "Band")

    @Test fun absentSongIsImportedWithItsDetails() = runBlocking {
        val loaded = imported()
        assertEquals(listOf(rejected), loaded.missingSongs)
        assertEquals(listOf(present), loaded.songs.map(SongRef::uri))
        assertEquals(ReviewDecision.REJECTED, loaded.decisions[absent])
        // The row now holds the JSON's details, not the stale v1 scan's, and stays out of the library.
        assertNull(database.libraryDao().track(absent))
    }

    @Test fun rejectionAppliesWhenTheSameFileReturnsUnderANewMediaStore() = runBlocking {
        val after = scanned(imported(), listOf(presentSong, rejected), version = "ms-2")
        assertEquals(ReviewDecision.REJECTED, after.decisions[absent])
        assertTrue(absent in after.songs.map(SongRef::uri))
        assertEquals(emptyList<SongRef>(), after.missingSongs)
        // Present again, and rejected: hidden from the library and Android Auto, offered for deletion.
        assertNull(database.libraryDao().track(absent))
        assertEquals(listOf(absent), after.toUiStateForTest().rejectedSongs.map(SongRef::uri))
    }

    @Test fun rejectionAppliesWhenTheSameFileReturnsToTheSameMediaStore() = runBlocking {
        val after = scanned(imported(), listOf(presentSong, rejected), version = "ms-1")
        assertEquals(ReviewDecision.REJECTED, after.decisions[absent])
        assertEquals(emptyList<SongRef>(), after.missingSongs)
    }

    @Test fun differentFileAtTheUriUnderAnUntrustedMediaStoreIsNotRejected() = runBlocking {
        val other = SongRef(absent, "Beta.mp3", title = "Beta", artist = "Other", durationMs = 90_000)
        val after = scanned(imported(), listOf(presentSong, other), version = "ms-2")
        assertNull(after.decisions[absent])
        assertFalse(absent in after.favorites)
        assertEquals(emptyList<SongRef>(), after.missingSongs)
        assertEquals(other, after.songs.first { it.uri == absent })
        assertNotNull(database.libraryDao().track(absent))
        assertEquals(emptyList<SongRef>(), after.toUiStateForTest().rejectedSongs)
    }

    @Test fun differentFileAtTheUriInTheSameMediaStoreIsNotRejected() = runBlocking {
        val other = SongRef(absent, "Beta.mp3", title = "Beta", artist = "Other", durationMs = 90_000)
        val after = scanned(imported(), listOf(presentSong, other), version = "ms-1")
        assertNull(after.decisions[absent])
        assertNotNull(database.libraryDao().track(absent))
    }

    @Test fun staleMissingRowsNeverVouchForARestoredRejection() = runBlocking {
        val loaded = imported()
        // A backup from before missing songs were kept rejects the same URI, with no details for it.
        val restored = PersistedState(
            songs = listOf(presentSong),
            decisions = mapOf(absent to ReviewDecision.REJECTED),
            mediaStoreVersion = "other-phone",
        )
        SessionStore(context, database).write(loaded, restored)
        val reloaded = SessionStore(context, database).load()
        // The row still holds the old details, but they no longer describe the restored rejection.
        assertEquals(emptyList<SongRef>(), reloaded.missingSongs)
        val after = scanned(reloaded, listOf(presentSong, rejected), version = "ms-2")
        assertNull(after.decisions[absent])
    }

    private fun PersistedState.toUiStateForTest() = AppUiState(songs = songs, decisions = decisions)
}
