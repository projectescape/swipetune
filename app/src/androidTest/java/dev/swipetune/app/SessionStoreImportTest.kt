package dev.swipetune.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File

/** Uses the app's real state file, so the user's state is set aside and put back around each test. */
class SessionStoreImportTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val stateFile = File(app.filesDir, "swipetune-state.json")
    private val backup = File(app.filesDir, "swipetune-state.test-backup.json")

    @Before fun setAside() {
        if (stateFile.exists()) check(stateFile.renameTo(backup))
    }

    @After fun restore() {
        stateFile.delete()
        if (backup.exists()) check(backup.renameTo(stateFile))
    }

    @Test fun malformedImportLeavesSavedStateIntact() {
        val song = SongRef("content://media/external/audio/media/1", "a.mp3")
        val store = SessionStore(app)
        store.save(PersistedState(songs = listOf(song), favorites = setOf(song.uri), decisions = mapOf(song.uri to ReviewDecision.KEPT)))

        assertThrows(IllegalArgumentException::class.java) {
            store.importJson("""{"songs":[null,{}],"decisions":{"x":"INVALID"}}""")
        }

        val reloaded = SessionStore(app).load()
        assertEquals(listOf(song.uri), reloaded.songs.map(SongRef::uri))
        assertEquals(setOf(song.uri), reloaded.favorites)
        assertEquals(mapOf(song.uri to ReviewDecision.KEPT), reloaded.decisions)
    }
}
