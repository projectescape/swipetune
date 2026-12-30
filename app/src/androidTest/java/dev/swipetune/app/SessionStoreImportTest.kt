package dev.swipetune.app

import android.app.Application
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A damaged backup must be refused before anything in Room is replaced. */
class SessionStoreImportTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefix = "import-test-" + System.nanoTime()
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
        listOf("appearance", "playback_features").forEach { app.deleteSharedPreferences(prefix + it) }
    }

    private fun backup(state: String): Uri {
        val file = File(dir, "backup.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(JSONObject().put("format", AppBackupManager.FORMAT).put("version", AppBackupManager.VERSION).toString().toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("state.json"))
            zip.write(state.toByteArray())
            zip.closeEntry()
        }
        return Uri.fromFile(file)
    }

    @Test fun malformedImportLeavesSavedStateIntact() = runBlocking {
        val song = SongRef("content://media/external/audio/media/1", "a.mp3")
        val store = SessionStore(context, database)
        val empty = store.load()
        val saved = empty.copy(songs = listOf(song), favorites = setOf(song.uri), decisions = mapOf(song.uri to ReviewDecision.KEPT))
        store.write(empty, saved)
        database.libraryDao().addPlayEvent(PlayEventEntity(trackUri = song.uri, startedAtMs = 1, listenedMs = 2, completed = true, skipped = false, source = "local"))

        var stateSaved = false
        try {
            AppBackupManager(context, database).restore(backup("""{"songs":[null,{}],"decisions":{"x":"INVALID"}}""")) { stateSaved = true }
            fail("A damaged backup was accepted")
        } catch (_: IllegalArgumentException) {
        }

        assertTrue(!stateSaved)
        val reloaded = SessionStore(context, database).load()
        assertEquals(listOf(song.uri), reloaded.songs.map(SongRef::uri))
        assertEquals(setOf(song.uri), reloaded.favorites)
        assertEquals(mapOf(song.uri to ReviewDecision.KEPT), reloaded.decisions)
        assertEquals(1, database.libraryDao().playEventsOnce().size)
    }
}
