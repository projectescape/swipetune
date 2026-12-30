package dev.swipetune.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.room.withTransaction

/**
 * Index writes held back until [commit]. The tracks table also holds the saved library's song
 * details, which the next scan compares files against before moving a rejection or other user
 * data. Writing a new scan's details first would let a different file at a reused URI vouch for
 * itself if the app stopped before the merged state was saved, so scans commit only after that.
 */
class PendingIndex internal constructor(private val writes: List<suspend (Map<String, SongRef>?) -> Unit>) {
    /**
     * Without [saved], indexes the scan as it was read. With it (the stored library by URI, possibly
     * empty) the snapshot is authoritative: only its songs are indexed, with its tags and edits, which
     * the merge may have changed (edits carried over to a re-matched song). A scanned song the snapshot
     * no longer has was removed after the scan and must not come back. The caller keeps saves from
     * running until this returns, so [saved] is still what Room holds.
     */
    suspend fun commit(saved: Map<String, SongRef>? = null) = writes.forEach { it(saved) }

    operator fun plus(other: PendingIndex) = PendingIndex(writes + other.writes)
}

class LibraryIndexer(
    private val context: Context,
    private val database: SwipeTuneDatabase = SwipeTuneDatabase.get(context),
) {
    suspend fun replaceSafRoot(
        rootUri: String,
        displayName: String,
        songs: List<SongRef>,
        scanStartedMs: Long,
        folderPaths: Map<String, String> = emptyMap(),
    ) = prepareSafRoot(rootUri, displayName, songs, scanStartedMs, folderPaths).commit()

    fun prepareSafRoot(
        rootUri: String,
        displayName: String,
        songs: List<SongRef>,
        scanStartedMs: Long,
        folderPaths: Map<String, String> = emptyMap(),
    ) = PendingIndex(listOf { saved ->
        index("saf:$rootUri", songs.authoritative(saved, SongRef::uri) { _, song -> song }, scanStartedMs, folderPaths = folderPaths)
        database.libraryDao().putRoot(
            ScanRootEntity(rootUri, displayName, "saf", lastScanMs = System.currentTimeMillis()),
        )
    })

    /** Reads MediaStore now; the returned index is written by [PendingIndex.commit]. */
    fun scanMediaStoreIfPermitted(transform: (SongRef) -> SongRef? = { it }): Pair<List<SongRef>, PendingIndex> {
        if (!hasMediaPermission()) return emptyList<SongRef>() to PendingIndex(emptyList())
        val started = System.currentTimeMillis()
        val songs = queryMediaStore(started).mapNotNull { row ->
            transform(row.song)?.let { row.copy(song = it) }
        }
        return songs.map(IndexedTrack::song) to PendingIndex(listOf { saved ->
            val final = songs.authoritative(saved, { it.song.uri }) { row, song -> row.copy(song = song) }
            index(MEDIA_STORE_SOURCE, final.map(IndexedTrack::song), started, final)
            database.libraryDao().putRoot(
                ScanRootEntity(MEDIA_STORE_ROOT, "Device audio", "media_store", lastScanMs = System.currentTimeMillis()),
            )
        })
    }

    private suspend fun index(
        source: String,
        songs: List<SongRef>,
        scanStartedMs: Long,
        enriched: List<IndexedTrack> = emptyList(),
        folderPaths: Map<String, String> = emptyMap(),
    ) {
        val enrichedByUri = enriched.associateBy { it.song.uri }
        val albumArtists = songs.associate { it.albumGroupKey to it.albumArtist }
        val tracks = songs.map { song ->
            val detail = enrichedByUri[song.uri]
            song.toEntity(source, scanStartedMs).copy(
                folderPath = detail?.folderPath ?: folderPaths[song.uri] ?: song.folderKey,
                sizeBytes = detail?.sizeBytes ?: 0,
                dateModifiedMs = detail?.dateModifiedMs ?: 0,
                mediaStoreId = detail?.mediaStoreId,
                albumKey = song.albumGroupKey,
                artworkKey = detail?.mediaStoreId?.let { "mediastore:$it" },
            )
        }
        database.withTransaction {
            val dao = database.libraryDao()
            val delta = indexChanges(dao.indexedTracks(source), tracks)
            delta.missing.chunked(SQL_BATCH).forEach { dao.markMissing(source, it) }
            if (delta.changed.isEmpty()) return@withTransaction
            dao.upsertTracks(delta.changed)
            val credits = delta.changed.associate { it.uri to splitArtistCredits(it.artistDisplay) }
            val artists = credits.values.flatten().distinctBy(::normalKey)
                .map { ArtistEntity(normalKey(it), it, it.lowercase()) }
            val albums = delta.changed.distinctBy { it.albumKey }.map {
                AlbumEntity(it.albumKey, it.albumTitle, it.albumTitle.lowercase(),
                    albumArtists[it.albumKey].orEmpty().ifBlank { it.artistDisplay })
            }
            dao.upsertArtists(artists)
            dao.upsertAlbums(albums)
            credits.keys.chunked(SQL_BATCH).forEach { dao.clearTrackArtists(it) }
            dao.putTrackArtists(credits.flatMap { (uri, names) ->
                names.mapIndexed { position, artist -> TrackArtistCrossRef(uri, normalKey(artist), position) }
            })
        }
    }

    private fun queryMediaStore(indexedAt: Long): List<IndexedTrack> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
        // Prefer separate tags when supported. Keep the packed TRACK fallback for older providers.
        fun query(columns: Array<String>) = context.contentResolver.query(
                collection,
                columns,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
            )
        val result = if (Build.VERSION.SDK_INT >= 30) {
            val withGenre = projection + MediaStore.Audio.Media.GENRE + MediaStore.Audio.Media.ALBUM_ARTIST
            try {
                query(withGenre + MediaStore.Audio.Media.CD_TRACK_NUMBER + MediaStore.Audio.Media.DISC_NUMBER)
            } catch (_: IllegalArgumentException) {
                try { query(withGenre) } catch (_: IllegalArgumentException) { query(projection) }
            }
        } else query(projection)
        return buildList {
            checkNotNull(result) { "Music is temporarily unavailable. Try scanning again." }.use { cursor ->
                val genreIndex = if (Build.VERSION.SDK_INT >= 30) cursor.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
                val albumArtistIndex = if (Build.VERSION.SDK_INT >= 30) cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST) else -1
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val fileIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val trackIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val cdIndex = if (Build.VERSION.SDK_INT >= 30) cursor.getColumnIndex(MediaStore.Audio.Media.CD_TRACK_NUMBER) else -1
                val discIndex = if (Build.VERSION.SDK_INT >= 30) cursor.getColumnIndex(MediaStore.Audio.Media.DISC_NUMBER) else -1
                val pathIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
                val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val modifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val path = cursor.getString(pathIndex).orEmpty().trimEnd('/')
                    val fileName = cursor.getString(fileIndex) ?: "Unknown track"
                    val (trackNumber, discNumber) = albumPosition(
                        cursor.getInt(trackIndex),
                        cdIndex.takeIf { it >= 0 }?.let(cursor::getString),
                        discIndex.takeIf { it >= 0 }?.let(cursor::getString),
                    )
                    val song = SongRef(
                        uri = ContentUris.withAppendedId(collection, id).toString(),
                        fileName = fileName,
                        title = cursor.getString(titleIndex)?.takeIf(String::isNotBlank) ?: fileName.substringBeforeLast('.'),
                        artist = cursor.getString(artistIndex)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown artist",
                        album = cursor.getString(albumIndex)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown album",
                        genre = genreIndex.takeIf { it >= 0 }?.let(cursor::getString)?.trim()
                            ?.takeIf { it.isNotEmpty() && it != "<unknown>" } ?: "Uncategorized",
                        folderName = path.substringAfterLast('/').ifBlank { "Music" },
                        folderPath = path,
                        durationMs = cursor.getLong(durationIndex),
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        albumArtist = albumArtistIndex.takeIf { it >= 0 }?.let(cursor::getString)?.trim()
                            ?.takeIf { it.isNotEmpty() && it != "<unknown>" }.orEmpty(),
                    )
                    add(
                        IndexedTrack(
                            song = song,
                            folderPath = path,
                            sizeBytes = cursor.getLong(sizeIndex),
                            dateModifiedMs = cursor.getLong(modifiedIndex) * 1000,
                            mediaStoreId = id,
                            indexedAt = indexedAt,
                        ),
                    )
                }
            }
        }
    }

    private fun hasMediaPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun normalKey(value: String): String = value.trim().lowercase()

    private data class IndexedTrack(
        val song: SongRef,
        val folderPath: String,
        val sizeBytes: Long,
        val dateModifiedMs: Long,
        val mediaStoreId: Long,
        val indexedAt: Long,
    )

    private companion object {
        // Older Android SQLite builds only permit 999 bind parameters per statement.
        const val SQL_BATCH = 900
        const val MEDIA_STORE_ROOT = "content://media/external/audio/media"
        const val MEDIA_STORE_SOURCE = "media_store"
    }
}

/** The scanned [this] as [saved] has it: unchanged without a snapshot, else only the snapshot's songs. */
private inline fun <T> List<T>.authoritative(saved: Map<String, SongRef>?, uri: (T) -> String, with: (T, SongRef) -> T): List<T> =
    if (saved == null) this else mapNotNull { item -> saved[uri(item)]?.let { with(item, it) } }

internal data class IndexChanges(val changed: List<TrackEntity>, val missing: List<String>)

internal fun indexChanges(previous: List<TrackEntity>, incoming: List<TrackEntity>): IndexChanges {
    // An empty scan means the source is unavailable, not that every file was deleted (see
    // scanLooksUnavailable). Room is the library's only copy, so it must not be emptied.
    if (incoming.isEmpty()) return IndexChanges(emptyList(), emptyList())
    val remaining = previous.associateByTo(hashMapOf(), TrackEntity::uri)
    val changed = incoming.filter { track ->
        val old = remaining.remove(track.uri)
        old == null || old.copy(lastIndexedMs = track.lastIndexedMs) != track
    }
    return IndexChanges(changed, remaining.keys.toList())
}

/**
 * Folder of a file picked through the system folder picker, unique on the device so two
 * folders with the same name stay apart. Path-style document IDs ("primary:Music/Rock/a.mp3")
 * give the real location, matching MediaStore's RELATIVE_PATH for internal storage. Opaque IDs
 * ("msf:42") fall back to the path walked from the picked folder.
 */
internal fun documentFolderPath(documentId: String?, fileName: String, walkedPath: String): String {
    val id = documentId ?: return walkedPath
    val volume = id.substringBefore(':', missingDelimiterValue = "")
    val path = id.substringAfter(':', missingDelimiterValue = "")
    if (volume.isEmpty() || !(path == fileName || path.endsWith("/$fileName"))) return walkedPath
    val folder = path.substringBeforeLast('/', missingDelimiterValue = "").trim('/')
    return if (volume == "primary") folder else "$volume:$folder"
}

// Split only on unambiguous credit separators. Commas and "&" are part of many real names
// ("Simon & Garfunkel", "Earth, Wind & Fire", "Tyler, The Creator").
private val ARTIST_SEPARATOR = Regex("\\s*;\\s*|\\s+(?:feat\\.?|ft\\.|featuring)\\s+", RegexOption.IGNORE_CASE)

internal fun splitArtistCredits(display: String): List<String> = display
    .split(ARTIST_SEPARATOR)
    .map(String::trim)
    .filter(String::isNotBlank)
    .ifEmpty { listOf("Unknown artist") }
