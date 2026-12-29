package dev.swipetune.app

import android.app.Application
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

/** A scan's index written after a newer save must not bring back a song that save removed. */
class PendingIndexTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefix = "index-test-" + System.nanoTime()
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

    private val a = SongRef("content://tree/a", "a.mp3", title = "A")
    private val b = SongRef("content://tree/b", "b.mp3", title = "B")

    private suspend fun scannedThenSaved(songs: List<SongRef>): Pair<PendingIndex, SessionStore> {
        val store = SessionStore(context, database)
        val empty = store.load()
        val scanned = empty.copy(songs = listOf(a, b))
        store.write(empty, scanned)
        val pending = LibraryIndexer(context, database).prepareSafRoot("root", "Test", listOf(a, b), 1)
        // A newer snapshot removes a song before the scan's index is written.
        store.write(scanned, scanned.copy(songs = songs))
        return pending to store
    }

    @Test fun aSongRemovedBetweenScanAndCommitStaysRemoved() = runBlocking {
        val (pending, store) = scannedThenSaved(listOf(a))
        assertEquals(listOf(a.uri), store.load().songs.map(SongRef::uri))
        pending.commit(mapOf(a.uri to a))
        assertEquals(listOf(a.uri), store.load().songs.map(SongRef::uri))
    }

    @Test fun anEmptySnapshotIsAuthoritativeToo() = runBlocking {
        val (pending, store) = scannedThenSaved(emptyList())
        pending.commit(emptyMap())
        assertEquals(emptyList<String>(), store.load().songs.map(SongRef::uri))
    }

    @Test fun aStandaloneIndexWritesTheScan() = runBlocking {
        LibraryIndexer(context, database).replaceSafRoot("root", "Test", listOf(a, b), 1)
        assertEquals(setOf(a.uri, b.uri), database.libraryDao().presentUris().toSet())
    }
}
