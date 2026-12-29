package dev.swipetune.app

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.DatabaseView
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(
    tableName = "tracks",
    indices = [
        Index("titleSort"), Index("albumKey"), Index("folderPath"), Index("dateModifiedMs"),
    ],
)
data class TrackEntity(
    @PrimaryKey val uri: String,
    val source: String,
    val fileName: String,
    val title: String,
    val titleSort: String,
    val artistDisplay: String,
    val albumTitle: String,
    val albumKey: String,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val trackNumber: Int,
    val discNumber: Int = 0,
    val year: Int = 0,
    val genreDisplay: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val replayGainTrackDb: Double? = null,
    val replayGainAlbumDb: Double? = null,
    val sizeBytes: Long = 0,
    val dateModifiedMs: Long = 0,
    val artworkKey: String? = null,
    val mediaStoreId: Long? = null,
    val lastIndexedMs: Long,
    /** Not reachable in the latest scan, or deleted in-app. Kept so user data and history still resolve. */
    val missing: Boolean = false,
    @ColumnInfo(defaultValue = "") val albumArtist: String = "",
    /** [SongEdit] as JSON: the original tags of a song edited in SwipeTune. */
    val editJson: String? = null,
    /**
     * Set only on a [missing] row whose details are one of [PersistedState.missingSongs]: an absent
     * song that still carries user data, kept so the file can be checked before that data is applied
     * again. Other missing rows may describe whatever file once had the URI, so they are never used
     * as evidence. SessionStore keeps this set exactly equal to the saved state's list.
     */
    @ColumnInfo(defaultValue = "0") val keptMissing: Boolean = false,
)

/** The one place that decides which tracks the library shows: present and not rejected in Review. */
@DatabaseView(
    viewName = "visible_tracks",
    value = "SELECT * FROM tracks WHERE missing = 0 AND uri NOT IN (SELECT trackUri FROM review_decisions WHERE decision = 'REJECTED')",
)
data class VisibleTrack(@Embedded val track: TrackEntity)

@Entity(tableName = "artists")
data class ArtistEntity(@PrimaryKey val key: String, val name: String, val sortName: String)

@Entity(tableName = "albums", indices = [Index("titleSort")])
data class AlbumEntity(
    @PrimaryKey val key: String,
    val title: String,
    val titleSort: String,
    val albumArtist: String,
    val year: Int = 0,
    val artworkKey: String? = null,
)

@Entity(
    tableName = "track_artists",
    primaryKeys = ["trackUri", "artistKey"],
    foreignKeys = [
        ForeignKey(entity = TrackEntity::class, parentColumns = ["uri"], childColumns = ["trackUri"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ArtistEntity::class, parentColumns = ["key"], childColumns = ["artistKey"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("artistKey")],
)
data class TrackArtistCrossRef(val trackUri: String, val artistKey: String, val position: Int)

@Entity(tableName = "scan_roots")
data class ScanRootEntity(
    @PrimaryKey val uri: String,
    val displayName: String,
    val source: String,
    val enabled: Boolean = true,
    val lastScanMs: Long = 0,
    val generation: Long = 0,
)

// User data deliberately has no foreign key to tracks. A favorite, decision or playlist entry can
// outlive its track row (a restore from another phone, a song on an unmounted SD card) and must
// not be refused or cascaded away; the UI resolves URIs through the current library instead.
@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val trackUri: String, val addedAtMs: Long)

@Entity(tableName = "review_decisions")
data class ReviewDecisionEntity(@PrimaryKey val trackUri: String, val decision: String, val decidedAtMs: Long)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val coverUri: String? = null,
    val smartRuleJson: String? = null,
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
)

// Keyed by position, not track: an imported M3U may list a song twice.
@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [
        ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("trackUri")],
)
data class PlaylistItemEntity(val playlistId: String, val trackUri: String, val position: Int, val addedAtMs: Long)

/** The Review card order. Rows before the saved cursor are already reviewed. */
@Entity(tableName = "review_queue")
data class ReviewQueueEntity(@PrimaryKey val position: Int, val trackUri: String)

/** Undo stack for the current Review session, oldest first. */
@Entity(tableName = "review_history")
data class ReviewHistoryEntity(@PrimaryKey val position: Int, val trackUri: String, val decision: String)

/** Single row (id 0) of library-wide state. */
@Entity(tableName = "library_state")
data class LibraryStateEntity(
    @PrimaryKey val id: Int = 0,
    val folderUri: String?,
    /** MediaStore database the saved content:// IDs belong to. IDs from another database mean other files. */
    val mediaStoreVersion: String?,
    val reviewFolderName: String?,
    val swipeCursor: Int,
)

@Entity(tableName = "play_events", indices = [Index("trackUri"), Index("startedAtMs")])
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackUri: String,
    val startedAtMs: Long,
    val listenedMs: Long,
    val completed: Boolean,
    val skipped: Boolean,
    val source: String,
)

/**
 * MediaStore database the `play_events` track URIs belong to, once they have been matched to it.
 * Absent: they belong to the same database as the saved library state.
 */
internal const val PLAY_EVENTS_MEDIA_STORE_MARKER = "play_events_media_store_version"

@Entity(tableName = "app_markers")
data class AppMarkerEntity(@PrimaryKey val key: String, val value: String)

data class AlbumSummary(
    val albumKey: String,
    val title: String,
    val artist: String,
    val trackCount: Int,
    val durationMs: Long,
)

data class ArtistSummary(val artist: String, val trackCount: Int, val albumCount: Int)
data class GenreSummary(val genre: String, val trackCount: Int)
data class FolderSummary(val folderPath: String, val folderName: String, val trackCount: Int)
data class HistorySummary(val trackUri: String, val lastPlayedMs: Long, val playCount: Int, val listenedMs: Long)

// The album's credited artist wins. Keys end in "|" when the files carry no album artist; the
// albums row then only holds a guess, so the credit is inferred from the tracks instead.
private const val ALBUM_CREDIT = "CASE WHEN t.albumKey NOT LIKE '%|' AND MAX(a.albumArtist) != '' THEN MAX(a.albumArtist) " +
    "WHEN COUNT(DISTINCT t.artistDisplay) > 1 THEN 'Various artists' ELSE MAX(t.artistDisplay) END"

@Dao
interface LibraryDao {
    // Library browsing (Android Auto and other media browsers). Paged in SQL.

    @Query("SELECT * FROM visible_tracks ORDER BY titleSort, uri LIMIT :limit OFFSET :offset")
    suspend fun tracks(limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT * FROM visible_tracks WHERE uri = :uri LIMIT 1")
    suspend fun track(uri: String): TrackEntity?

    @Query("SELECT * FROM visible_tracks WHERE albumKey = :albumKey ORDER BY trackNumber <= 0, MAX(1, discNumber), trackNumber, titleSort LIMIT :limit OFFSET :offset")
    suspend fun albumTracks(albumKey: String, limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT * FROM visible_tracks WHERE artistDisplay = :artist ORDER BY albumTitle COLLATE NOCASE, discNumber, trackNumber, titleSort LIMIT :limit OFFSET :offset")
    suspend fun artistTracks(artist: String, limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT * FROM visible_tracks WHERE genreDisplay = :genre ORDER BY artistDisplay COLLATE NOCASE, albumTitle COLLATE NOCASE, trackNumber LIMIT :limit OFFSET :offset")
    suspend fun genreTracks(genre: String, limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT * FROM visible_tracks WHERE folderPath = :folderPath ORDER BY titleSort LIMIT :limit OFFSET :offset")
    suspend fun folderTracks(folderPath: String, limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT * FROM visible_tracks WHERE title LIKE '%' || :query || '%' OR artistDisplay LIKE '%' || :query || '%' OR albumTitle LIKE '%' || :query || '%' ORDER BY titleSort LIMIT :limit OFFSET :offset")
    suspend fun searchTracks(query: String, limit: Int, offset: Int): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM visible_tracks WHERE title LIKE '%' || :query || '%' OR artistDisplay LIKE '%' || :query || '%' OR albumTitle LIKE '%' || :query || '%'")
    suspend fun searchCount(query: String): Int

    @Query("SELECT t.albumKey, t.albumTitle AS title, $ALBUM_CREDIT AS artist, COUNT(*) AS trackCount, SUM(t.durationMs) AS durationMs FROM visible_tracks t LEFT JOIN albums a ON a.`key` = t.albumKey GROUP BY t.albumKey ORDER BY title COLLATE NOCASE")
    fun observeAlbums(): Flow<List<AlbumSummary>>

    @Query("SELECT t.albumKey, t.albumTitle AS title, $ALBUM_CREDIT AS artist, COUNT(*) AS trackCount, SUM(t.durationMs) AS durationMs FROM visible_tracks t LEFT JOIN albums a ON a.`key` = t.albumKey GROUP BY t.albumKey ORDER BY title COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun albums(limit: Int, offset: Int): List<AlbumSummary>

    @Query("SELECT artistDisplay AS artist, COUNT(*) AS trackCount, COUNT(DISTINCT albumKey) AS albumCount FROM visible_tracks GROUP BY artistDisplay ORDER BY artist COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun artists(limit: Int, offset: Int): List<ArtistSummary>

    @Query("SELECT genreDisplay AS genre, COUNT(*) AS trackCount FROM visible_tracks WHERE genreDisplay != '' GROUP BY genreDisplay ORDER BY genre COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun genres(limit: Int, offset: Int): List<GenreSummary>

    @Query("SELECT folderPath, folderName, COUNT(*) AS trackCount FROM visible_tracks GROUP BY folderPath, folderName ORDER BY folderPath COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun folders(limit: Int, offset: Int): List<FolderSummary>

    // Indexing.

    @Upsert suspend fun upsertTracks(items: List<TrackEntity>)
    @Upsert suspend fun upsertArtists(items: List<ArtistEntity>)
    @Upsert suspend fun upsertAlbums(items: List<AlbumEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTrackArtists(items: List<TrackArtistCrossRef>)
    @Upsert suspend fun putRoot(root: ScanRootEntity)

    @Query("SELECT * FROM tracks WHERE source = :source AND missing = 0")
    suspend fun indexedTracks(source: String): List<TrackEntity>

    @Query("UPDATE tracks SET missing = 1 WHERE source = :source AND uri IN (:uris)")
    suspend fun markMissing(source: String, uris: List<String>)

    @Query("DELETE FROM track_artists WHERE trackUri IN (:uris)")
    suspend fun clearTrackArtists(uris: List<String>)

    // Library state. SessionStore is the only writer; see StateChanges.kt.

    @Query("SELECT * FROM tracks WHERE missing = 0")
    suspend fun presentTracks(): List<TrackEntity>

    @Query("SELECT uri FROM tracks WHERE missing = 0")
    suspend fun presentUris(): List<String>

    @Query("UPDATE tracks SET missing = 1 WHERE uri IN (:uris)")
    suspend fun markMissing(uris: List<String>)

    /** Writes what SwipeTune knows about a song without touching the scanner's file details. */
    @Query(
        "UPDATE tracks SET fileName = :fileName, title = :title, titleSort = :titleSort, artistDisplay = :artist, " +
            "albumTitle = :album, albumKey = :albumKey, albumArtist = :albumArtist, folderName = :folderName, " +
            "genreDisplay = :genre, durationMs = :durationMs, trackNumber = :trackNumber, discNumber = :discNumber, " +
            "editJson = :editJson, missing = 0, keptMissing = 0 WHERE uri = :uri",
    )
    suspend fun updateSong(
        uri: String, fileName: String, title: String, titleSort: String, artist: String, album: String,
        albumKey: String, albumArtist: String, folderName: String, genre: String, durationMs: Long,
        trackNumber: Int, discNumber: Int, editJson: String?,
    ): Int

    /** Stores the details of an absent song that still carries user data ([PersistedState.missingSongs]). */
    @Query(
        "UPDATE tracks SET fileName = :fileName, title = :title, titleSort = :titleSort, artistDisplay = :artist, " +
            "albumTitle = :album, albumKey = :albumKey, albumArtist = :albumArtist, folderName = :folderName, " +
            "genreDisplay = :genre, durationMs = :durationMs, trackNumber = :trackNumber, discNumber = :discNumber, " +
            "editJson = :editJson, missing = 1, keptMissing = 1 WHERE uri = :uri",
    )
    suspend fun keepMissingSong(
        uri: String, fileName: String, title: String, titleSort: String, artist: String, album: String,
        albumKey: String, albumArtist: String, folderName: String, genre: String, durationMs: Long,
        trackNumber: Int, discNumber: Int, editJson: String?,
    ): Int

    @Query("UPDATE tracks SET keptMissing = 0 WHERE uri IN (:uris)")
    suspend fun releaseMissingSongs(uris: List<String>)

    @Query("SELECT * FROM tracks WHERE missing = 1 AND keptMissing = 1")
    suspend fun keptMissingTracks(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTrack(track: TrackEntity)

    @Query("SELECT * FROM review_decisions") suspend fun decisions(): List<ReviewDecisionEntity>
    @Upsert suspend fun putReviewDecisions(items: List<ReviewDecisionEntity>)
    @Query("DELETE FROM review_decisions WHERE trackUri IN (:uris)") suspend fun deleteReviewDecisions(uris: List<String>)

    @Query("SELECT trackUri FROM favorites ORDER BY addedAtMs, rowid") suspend fun favoriteUris(): List<String>
    @Upsert suspend fun putFavorites(items: List<FavoriteEntity>)
    @Query("DELETE FROM favorites WHERE trackUri IN (:uris)") suspend fun deleteFavorites(uris: List<String>)

    @Query("SELECT * FROM playlists ORDER BY position, createdAtMs") suspend fun playlists(): List<PlaylistEntity>
    @Query("SELECT * FROM playlist_items ORDER BY playlistId, position") suspend fun playlistItems(): List<PlaylistItemEntity>
    @Query("UPDATE playlists SET name = :name, coverUri = :coverUri, position = :position, updatedAtMs = :now WHERE id = :id")
    suspend fun updatePlaylist(id: String, name: String, coverUri: String?, position: Int, now: Long): Int
    @Insert suspend fun insertPlaylist(item: PlaylistEntity)
    @Query("DELETE FROM playlists WHERE id IN (:ids)") suspend fun deletePlaylists(ids: List<String>)
    @Query("DELETE FROM playlist_items WHERE playlistId = :id AND position >= :from") suspend fun trimPlaylist(id: String, from: Int)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPlaylistItems(items: List<PlaylistItemEntity>)

    @Query("SELECT trackUri FROM review_queue ORDER BY position") suspend fun reviewQueue(): List<String>
    @Query("DELETE FROM review_queue WHERE position >= :from") suspend fun trimReviewQueue(from: Int)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putReviewQueue(items: List<ReviewQueueEntity>)

    @Query("SELECT * FROM review_history ORDER BY position") suspend fun reviewHistory(): List<ReviewHistoryEntity>
    @Query("DELETE FROM review_history WHERE position >= :from") suspend fun trimReviewHistory(from: Int)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putReviewHistory(items: List<ReviewHistoryEntity>)

    @Query("SELECT * FROM library_state WHERE id = 0") suspend fun libraryState(): LibraryStateEntity?
    @Upsert suspend fun putLibraryState(state: LibraryStateEntity)

    // History.

    @Insert suspend fun addPlayEvent(event: PlayEventEntity): Long

    @Query("SELECT * FROM play_events ORDER BY startedAtMs")
    suspend fun playEventsOnce(): List<PlayEventEntity>

    @Query("DELETE FROM play_events")
    suspend fun clearPlayEvents()

    @Insert suspend fun addPlayEvents(events: List<PlayEventEntity>)

    @Query("SELECT trackUri, MAX(startedAtMs) AS lastPlayedMs, COUNT(*) AS playCount, SUM(listenedMs) AS listenedMs FROM play_events GROUP BY trackUri ORDER BY lastPlayedMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<HistorySummary>>

    @Query("SELECT * FROM app_markers WHERE `key` = :key LIMIT 1")
    suspend fun marker(key: String): AppMarkerEntity?
    @Upsert suspend fun putMarker(marker: AppMarkerEntity)
    @Query("DELETE FROM app_markers WHERE `key` = :key")
    suspend fun deleteMarker(key: String)
    @Query("SELECT `key` FROM app_markers WHERE `key` LIKE 'keep-pair/%'")
    suspend fun keptPairs(): List<String>
    @Query("DELETE FROM app_markers WHERE `key` LIKE 'keep-pair/%'")
    suspend fun resetKeptPairs()
}

@Database(
    entities = [
        TrackEntity::class, ArtistEntity::class, AlbumEntity::class,
        TrackArtistCrossRef::class, ScanRootEntity::class,
        FavoriteEntity::class, ReviewDecisionEntity::class,
        PlaylistEntity::class, PlaylistItemEntity::class, PlayEventEntity::class, AppMarkerEntity::class,
        ReviewQueueEntity::class, ReviewHistoryEntity::class, LibraryStateEntity::class,
    ],
    views = [VisibleTrack::class],
    version = 2,
    exportSchema = true,
)
abstract class SwipeTuneDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        @Volatile private var instance: SwipeTuneDatabase? = null

        fun get(context: Context): SwipeTuneDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, SwipeTuneDatabase::class.java, "swipetune.db")
                .addMigrations(MIGRATION_1_2)
                .openHelperFactory(KeepCorruptDatabaseFactory())
                .enableMultiInstanceInvalidation()
                .build()
                .also { instance = it }
        }
    }
}

/**
 * SQLite deletes a database it finds corrupt and starts over. Room is now the only copy of the
 * user's library state, so keep the damaged file next to it first, as the JSON store used to.
 */
private class KeepCorruptDatabaseFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val callback = configuration.callback
        val keeping = object : SupportSQLiteOpenHelper.Callback(callback.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = callback.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = callback.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = callback.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = callback.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = callback.onOpen(db)
            override fun onCorruption(db: SupportSQLiteDatabase) {
                runCatching {
                    val path = db.path ?: return@runCatching
                    val kept = "swipetune.corrupt-${System.currentTimeMillis()}.db"
                    listOf("", "-wal").map { File(path + it) }.filter(File::exists).forEach { file ->
                        file.copyTo(File(file.parentFile, kept + file.name.removePrefix(File(path).name)), overwrite = true)
                    }
                    SessionStore.reportCorruptDatabase(kept)
                }.onFailure { android.util.Log.e("SwipeTune", "Couldn't keep the corrupt database", it) }
                callback.onCorruption(db)
            }
        }
        return delegate.create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .callback(keeping)
                .noBackupDirectory(configuration.useNoBackupDirectory)
                .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
                .build(),
        )
    }
}

/**
 * v2 makes Room the only store of library and user data (it used to mirror swipetune-state.json).
 * Existing rows are copied, never dropped, except the three tables nothing ever wrote.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `albumArtist` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `editJson` TEXT")
        // No v1 row is known to describe the file its user data was for, so none starts out kept.
        db.execSQL("ALTER TABLE `tracks` ADD COLUMN `keptMissing` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `playlists` ADD COLUMN `position` INTEGER NOT NULL DEFAULT 0")

        // Never written by any version: genres were always read from tracks.genreDisplay,
        // and folder exclusions were never implemented.
        db.execSQL("DROP TABLE IF EXISTS `track_genres`")
        db.execSQL("DROP TABLE IF EXISTS `genres`")
        db.execSQL("DROP TABLE IF EXISTS `folder_exclusions`")

        // Rebuild user tables without the foreign key to tracks (SQLite can't drop a constraint).
        db.execSQL("CREATE TABLE `favorites_v2` (`trackUri` TEXT NOT NULL, `addedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackUri`))")
        db.execSQL("INSERT INTO `favorites_v2` (`trackUri`, `addedAtMs`) SELECT `trackUri`, `addedAtMs` FROM `favorites`")
        db.execSQL("DROP TABLE `favorites`")
        db.execSQL("ALTER TABLE `favorites_v2` RENAME TO `favorites`")

        db.execSQL("CREATE TABLE `review_decisions_v2` (`trackUri` TEXT NOT NULL, `decision` TEXT NOT NULL, `decidedAtMs` INTEGER NOT NULL, PRIMARY KEY(`trackUri`))")
        db.execSQL("INSERT INTO `review_decisions_v2` (`trackUri`, `decision`, `decidedAtMs`) SELECT `trackUri`, `decision`, `decidedAtMs` FROM `review_decisions`")
        db.execSQL("DROP TABLE `review_decisions`")
        db.execSQL("ALTER TABLE `review_decisions_v2` RENAME TO `review_decisions`")

        db.execSQL(
            "CREATE TABLE `playlist_items_v2` (`playlistId` TEXT NOT NULL, `trackUri` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`addedAtMs` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `position`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "INSERT INTO `playlist_items_v2` (`playlistId`, `trackUri`, `position`, `addedAtMs`) " +
                "SELECT `playlistId`, `trackUri`, `position`, `addedAtMs` FROM `playlist_items`",
        )
        db.execSQL("DROP TABLE `playlist_items`")
        db.execSQL("ALTER TABLE `playlist_items_v2` RENAME TO `playlist_items`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_trackUri` ON `playlist_items` (`trackUri`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `review_queue` (`position` INTEGER NOT NULL, `trackUri` TEXT NOT NULL, PRIMARY KEY(`position`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `review_history` (`position` INTEGER NOT NULL, `trackUri` TEXT NOT NULL, `decision` TEXT NOT NULL, PRIMARY KEY(`position`))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `library_state` (`id` INTEGER NOT NULL, `folderUri` TEXT, `mediaStoreVersion` TEXT, " +
                "`reviewFolderName` TEXT, `swipeCursor` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE VIEW `visible_tracks` AS SELECT * FROM tracks WHERE missing = 0 AND uri NOT IN " +
                "(SELECT trackUri FROM review_decisions WHERE decision = 'REJECTED')",
        )
    }
}

internal fun SongRef.toEntity(source: String, indexedAt: Long): TrackEntity = TrackEntity(
    uri = uri,
    source = source,
    fileName = fileName,
    title = title,
    titleSort = title.lowercase(),
    artistDisplay = artist,
    albumTitle = album,
    albumKey = albumGroupKey,
    folderName = folderName,
    folderPath = folderKey,
    genreDisplay = genre,
    durationMs = durationMs,
    trackNumber = trackNumber,
    discNumber = discNumber,
    lastIndexedMs = indexedAt,
    albumArtist = albumArtist,
    editJson = edit?.json()?.toString(),
)

internal fun TrackEntity.toSongRef(): SongRef = SongRef(
    uri = uri,
    fileName = fileName,
    title = title,
    artist = artistDisplay,
    album = albumTitle,
    folderName = folderName,
    genre = genreDisplay.ifBlank { "Uncategorized" },
    durationMs = durationMs,
    trackNumber = trackNumber,
    discNumber = discNumber,
    edit = editJson?.let { runCatching { SongEdit.read(JSONObject(it)) }.getOrNull() },
    albumArtist = albumArtist,
    // Rows without a known path store the folder name there; a blank path means the same thing.
    folderPath = folderPath.takeIf { it != folderName }.orEmpty(),
)
