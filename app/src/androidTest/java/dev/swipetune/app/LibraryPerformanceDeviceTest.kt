package dev.swipetune.app

import android.app.Application
import android.content.ContextWrapper
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryPerformanceDeviceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun largeIndexSurvivesRescanDeletionAndRestore() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(app, SwipeTuneDatabase::class.java).build()
        try {
            val indexer = LibraryIndexer(app, database)
            val songs = List(2050) { SongRef("test:$it", "File $it", artist = "Artist $it") }
            suspend fun index(list: List<SongRef>, at: Long): List<TrackEntity> {
                indexer.replaceSafRoot("probe", "Test", list, at)
                return database.libraryDao().indexedTracks("saf:probe")
            }
            assertEquals(2050, index(songs, 1).size)
            assertTrue(index(songs, 2).all { it.lastIndexedMs == 1L })
            assertEquals(1, index(songs.take(1), 3).size)
            val restored = index(songs, 4)
            assertEquals(2050, restored.size)
            assertEquals(2049, restored.count { it.lastIndexedMs == 4L })
        } finally { database.close() }
    }

    @Test fun checkpointsDoNotRewriteQueueOrLeakAcrossReplacement() {
        val prefix = "test-" + System.nanoTime()
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(prefix + name, mode)
        }
        try {
            val prefs = context.getSharedPreferences("playback", 0)
            prefs.edit().putString("snapshot", """{"items":[{"id":"a"},{"id":"b"}],"index":0,"position":7}""").apply()
            val store = PlaybackStore(context)
            val old = store.load()
            assertEquals(7L, old.positionMs)
            val queue = prefs.getString("snapshot", null)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val player = ExoPlayer.Builder(app).build()
                try {
                    player.setMediaItems(old.items, 1, 1234L)
                    player.shuffleModeEnabled = true
                    store.checkpoint(player)
                } finally { player.release() }
            }
            val restored = PlaybackStore(context).load()
            assertEquals(1, restored.currentIndex)
            assertEquals(1234L, restored.positionMs)
            assertTrue(restored.shuffleEnabled)
            assertEquals(queue, prefs.getString("snapshot", null))
            val replacement = PlaybackSnapshot(listOf(MediaItem.Builder().setMediaId("c").build()))
            store.publish(store.encode(replacement))
            val fresh = PlaybackStore(context).load()
            assertEquals("c", fresh.items.single().mediaId)
            assertEquals(0L, fresh.positionMs)
            assertFalse(fresh.shuffleEnabled)
        } finally {
            app.deleteSharedPreferences(prefix + "playback")
            app.deleteSharedPreferences(prefix + "playback_position")
        }
    }
}
