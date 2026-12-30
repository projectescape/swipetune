package dev.swipetune.app

import android.app.Application
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DatabaseMigrationTest {
    private val name = "migration-test.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SwipeTuneDatabase::class.java)

    private fun track(uri: String, title: String, missing: Int = 0) =
        "INSERT INTO tracks (uri, source, fileName, title, titleSort, artistDisplay, albumTitle, albumKey, folderName, folderPath, " +
            "durationMs, trackNumber, discNumber, year, genreDisplay, codec, bitrate, sampleRate, sizeBytes, dateModifiedMs, " +
            "lastIndexedMs, missing) VALUES ('$uri', 'media_store', '$title.mp3', '$title', '${title.lowercase()}', 'Artist', " +
            "'Album', 'album|', 'Rock', 'Music/Rock', 1000, 1, 1, 0, 'Pop', '', 0, 0, 10, 20, 5, $missing)"

    @Test fun everyV1RowSurvivesAndTheSchemaMatches() {
        helper.createDatabase(name, 1).use { db ->
            db.execSQL(track("u1", "One"))
            db.execSQL(track("u2", "Two"))
            db.execSQL(track("u3", "Three", missing = 1))
            db.execSQL("INSERT INTO favorites VALUES ('u1', 7)")
            db.execSQL("INSERT INTO review_decisions VALUES ('u2', 'REJECTED', 8)")
            db.execSQL("INSERT INTO playlists VALUES ('p', 'Mix', 1, 2, NULL, NULL)")
            db.execSQL("INSERT INTO playlist_items VALUES ('p', 'u2', 0, 3)")
            db.execSQL("INSERT INTO playlist_items VALUES ('p', 'u1', 1, 3)")
            db.execSQL("INSERT INTO play_events (trackUri, startedAtMs, listenedMs, completed, skipped, source) VALUES ('u1', 1, 2, 1, 0, 'local')")
            db.execSQL("INSERT INTO app_markers VALUES ('keep-pair/a', '1')")
            db.execSQL("INSERT INTO genres VALUES ('pop', 'Pop', 'pop')")
        }

        // Validates every table, index, foreign key and the view against 2.json.
        helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2).use { db ->
            db.query("SELECT uri, albumArtist, editJson, keptMissing FROM tracks ORDER BY uri").use { c ->
                assertEquals(3, c.count)
                c.moveToFirst()
                assertEquals("", c.getString(1))
                assertEquals(true, c.isNull(2))
                // No v1 row is evidence of which file a decision was for.
                repeat(c.count) { c.moveToPosition(it); assertEquals(0, c.getInt(3)) }
            }
            db.query("SELECT uri FROM visible_tracks").use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("u1", c.getString(0))
            }
            db.query("SELECT trackUri, addedAtMs FROM favorites").use { c -> c.moveToFirst(); assertEquals("u1", c.getString(0)); assertEquals(7, c.getLong(1)) }
            db.query("SELECT decision, decidedAtMs FROM review_decisions WHERE trackUri = 'u2'").use { c -> c.moveToFirst(); assertEquals("REJECTED", c.getString(0)); assertEquals(8, c.getLong(1)) }
            db.query("SELECT trackUri FROM playlist_items WHERE playlistId = 'p' ORDER BY position").use { c ->
                assertEquals(listOf("u2", "u1"), List(c.count) { c.moveToPosition(it); c.getString(0) })
            }
            db.query("SELECT position FROM playlists").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM play_events").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM app_markers").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            // Without a foreign key, data for a song that isn't indexed can now be stored.
            db.execSQL("INSERT INTO favorites VALUES ('not-indexed', 9)")
            db.execSQL("INSERT INTO playlist_items VALUES ('p', 'u1', 2, 4)")
        }
    }

    @Test fun migratedDatabaseOpensWithRoom() = runBlocking {
        helper.createDatabase(name, 1).use { db -> db.execSQL(track("u1", "One")) }
        val app = ApplicationProvider.getApplicationContext<Application>()
        val database = Room.databaseBuilder(app, SwipeTuneDatabase::class.java, name).addMigrations(MIGRATION_1_2).build()
        try {
            val dao = database.libraryDao()
            assertEquals(listOf("u1"), dao.tracks(10, 0).map(TrackEntity::uri))
            assertEquals(emptyList<TrackEntity>(), dao.tracks(10, 1))
            assertNull(dao.libraryState())
        } finally {
            database.close()
        }
    }
}
