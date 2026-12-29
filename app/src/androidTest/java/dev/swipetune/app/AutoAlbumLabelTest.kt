package dev.swipetune.app

import android.app.Application
import android.content.ComponentName
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Browses the albums Android Auto sees. Uses its own scan root and removes it afterwards. */
class AutoAlbumLabelTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val root = "test-auto-albums-${System.nanoTime()}"

    private fun song(id: String, artist: String, albumArtist: String, album: String = "Greatest Hits $root") =
        SongRef("file:///$root/$id.mp3", "$id.mp3", title = id, artist = artist, album = album, albumArtist = albumArtist)

    @After fun cleanUp() {
        val db = SwipeTuneDatabase.get(app).openHelper.writableDatabase
        db.execSQL("DELETE FROM albums WHERE `key` IN (SELECT albumKey FROM tracks WHERE source = ?)", arrayOf("saf:$root"))
        db.execSQL("DELETE FROM tracks WHERE source = ?", arrayOf("saf:$root"))
        db.execSQL("DELETE FROM scan_roots WHERE uri = ?", arrayOf(root))
    }

    @Test fun sameTitledAlbumsShowTheirAlbumArtists() {
        runBlocking {
            LibraryIndexer(app).replaceSafRoot(root, "Test", listOf(
                song("q1", "Queen", "Queen"),
                // A guest credit on one track must not turn Queen's album into "Various artists".
                song("q2", "Queen & David Bowie", "Queen"),
                song("a1", "ABBA", "ABBA"),
                song("c1", "Artist One", "", album = "Untagged Mix $root"),
                song("c2", "Artist Two", "", album = "Untagged Mix $root"),
            ), System.currentTimeMillis())
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val browser = MediaBrowser.Builder(app, token).buildAsync().get(10, TimeUnit.SECONDS)
        try {
            fun <T> onMain(call: () -> ListenableFuture<T>): T {
                lateinit var future: ListenableFuture<T>
                instrumentation.runOnMainSync { future = call() }
                return future.get(10, TimeUnit.SECONDS)
            }
            val albums = onMain { browser.getChildren(PlaybackService.ALBUMS, 0, Int.MAX_VALUE, null) }.value!!
            fun labels(predicate: (MediaItem) -> Boolean) = albums.filter(predicate).map {
                with(it.mediaMetadata) { listOf(title, subtitle, artist, albumArtist).map { value -> value?.toString() } }
            }.sortedBy { it[1] }

            assertEquals(
                listOf(listOf("Greatest Hits $root", "ABBA", "ABBA", "ABBA"), listOf("Greatest Hits $root", "Queen", "Queen", "Queen")),
                labels { it.mediaMetadata.title?.toString() == "Greatest Hits $root" },
            )
            assertEquals(
                listOf(listOf("Untagged Mix $root", "Various artists", "Various artists", "Various artists")),
                labels { it.mediaMetadata.title?.toString() == "Untagged Mix $root" },
            )
        } finally {
            instrumentation.runOnMainSync { browser.release() }
        }
    }
}
