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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A restore's lyrics and settings follow the restored library, and only once it is saved. */
class BackupRestoreTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefix = "restore-test-" + System.nanoTime()
    private val dir = File(app.cacheDir, prefix).apply { mkdirs() }
    private val context = object : ContextWrapper(app) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(prefix + name, mode)
    }
    private lateinit var database: SwipeTuneDatabase

    private fun id(n: Int) = "content://media/external/audio/media/$n"
    private val lyricsDir get() = File(dir, "lyrics")
    private fun lyric(uri: String) = File(lyricsDir, lyricsFileName(uri)).takeIf(File::exists)?.readText()
    private fun putLyric(uri: String, text: String) = File(lyricsDir.apply { mkdirs() }, lyricsFileName(uri)).writeText(text)

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(app, SwipeTuneDatabase::class.java).build()
    }

    @After fun close() {
        database.close()
        dir.deleteRecursively()
        listOf("appearance", "playback_features").forEach { app.deleteSharedPreferences(prefix + it) }
    }

    private fun backup(state: String, lyrics: Map<String, String> = emptyMap(), replayGain: Boolean = false): Uri {
        val file = File(dir, "backup-${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(
                JSONObject().put("format", AppBackupManager.FORMAT).put("version", AppBackupManager.VERSION)
                    .put("playback", JSONObject().put("replayGainEnabled", replayGain))
                    .toString().toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("state.json"))
            zip.write(state.toByteArray())
            zip.closeEntry()
            lyrics.forEach { (uri, text) ->
                zip.putNextEntry(ZipEntry("lyrics/${lyricsFileName(uri)}"))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return Uri.fromFile(file)
    }

    @Test fun restoredLyricsFollowOnlyTheBackupsOwnSongs() = runBlocking {
        // This device: B at ID 1 with its own lyrics, A at ID 2.
        putLyric(id(1), "B local")
        val store = SessionStore(context, database)
        val state = """{"songs":[{"uri":"${id(1)}","fileName":"a.mp3"},{"uri":"${id(3)}","fileName":"c.mp3"}],"decisions":{},"mediaStoreVersion":"other-device"}"""
        // The backup: A at ID 1 without lyrics, C at ID 3 with lyrics.
        AppBackupManager(context, database).restore(backup(state, mapOf(id(3) to "C archive"))) { restored ->
            store.write(store.load(), restored)
        }
        // Nothing is placed by ID before the scan has matched the songs.
        assertEquals("B local", lyric(id(1)))
        assertEquals(null, lyric(id(3)))

        // The post-restore scan matched A (1 -> 2) and C (3 -> 4).
        LyricsRepository(context).followMatches(mapOf(id(1) to id(2), id(3) to id(4)), firstMatch = true)
        assertEquals("B local", lyric(id(1)))
        assertEquals(null, lyric(id(2)))
        assertEquals("C archive", lyric(id(4)))
        assertEquals(null, lyric(id(3)))

        // Later re-matches move this device's lyrics again.
        LyricsRepository(context).followMatches(mapOf(id(1) to id(5)), firstMatch = true)
        assertEquals("B local", lyric(id(5)))
    }

    @Test fun aFailedRestoreKeepsLyricsSettingsLibraryAndHistory() = runBlocking {
        val song = SongRef(id(1), "a.mp3")
        val store = SessionStore(context, database)
        val empty = store.load()
        val saved = empty.copy(songs = listOf(song), favorites = setOf(song.uri), mediaStoreVersion = "this-device")
        store.write(empty, saved)
        database.libraryDao().addPlayEvent(PlayEventEntity(trackUri = song.uri, startedAtMs = 1, listenedMs = 2, completed = true, skipped = false, source = "local"))
        putLyric(song.uri, "current")
        val preferences = PlaybackPreferencesStore(context)
        preferences.save(preferences.load().copy(replayGainEnabled = true))

        val state = """{"songs":[{"uri":"${song.uri}","fileName":"other.mp3"}],"decisions":{},"mediaStoreVersion":"this-device"}"""
        try {
            AppBackupManager(context, database).restore(backup(state, mapOf(song.uri to "archive"), replayGain = false)) { restored ->
                store.write(saved, restored)
                error("disk full")
            }
            fail("The failed save was not reported")
        } catch (_: IllegalStateException) {
        }

        assertEquals("current", lyric(song.uri))
        assertTrue(preferences.load().replayGainEnabled)
        // A scan finds no pending restored lyrics, so nothing replaces the current file.
        LyricsRepository(context).followMatches(null, firstMatch = false)
        assertEquals("current", lyric(song.uri))
        val reloaded = SessionStore(context, database).load()
        assertEquals(listOf(song.uri), reloaded.songs.map(SongRef::uri))
        assertEquals(setOf(song.uri), reloaded.favorites)
        assertEquals(1, database.libraryDao().playEventsOnce().size)
        assertFalse(dir.list().orEmpty().any { it.startsWith("lyrics-") })
    }

    @Test fun aSuccessfulRestorePublishesLyricsAndSettings() = runBlocking {
        val song = SongRef(id(1), "a.mp3")
        putLyric(song.uri, "current")
        val preferences = PlaybackPreferencesStore(context)
        preferences.save(preferences.load().copy(replayGainEnabled = true))
        val store = SessionStore(context, database)
        val state = """{"songs":[{"uri":"${song.uri}","fileName":"a.mp3"}],"decisions":{},"mediaStoreVersion":"this-device"}"""
        AppBackupManager(context, database).restore(backup(state, mapOf(song.uri to "archive"))) { restored ->
            store.write(store.load(), restored)
        }
        assertFalse(preferences.load().replayGainEnabled)
        // Same device (trusted IDs): the backup's lyrics keep their keys.
        LyricsRepository(context).followMatches(null, firstMatch = false)
        assertEquals("archive", lyric(song.uri))
        assertEquals(listOf("lyrics"), dir.list().orEmpty().filter { it.startsWith("lyrics") })
    }
}
