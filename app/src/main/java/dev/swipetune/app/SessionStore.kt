package dev.swipetune.app

import android.content.Context
import android.util.AtomicFile
import androidx.core.content.edit
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Library and user data, stored in Room. Appearance settings live in SharedPreferences.
 *
 * Until 0.7 this was a single swipetune-state.json rewritten on every action. The first
 * [load] after upgrading imports that file once (see [importLegacyJson]) and keeps it as
 * swipetune-state.migrated.json.
 */
class SessionStore(
    context: Context,
    private val database: SwipeTuneDatabase = SwipeTuneDatabase.get(context),
) {
    private val filesDir = context.filesDir
    private val legacyFile = AtomicFile(filesDir.resolve(LEGACY_FILE))
    private val appearanceStore = AppearanceStore(context)
    private val dao get() = database.libraryDao()

    /** Set when the saved state could not be read and was moved aside instead of overwritten. */
    val recoveryNotice: String? get() = notice

    suspend fun load(): PersistedState {
        importLegacyJson()
        return read()
    }

    /** The pre-Room JSON state, read without changing anything. Only for showing data when Room can't open. */
    fun legacySnapshot(): PersistedState? = listOf(legacyFile, AtomicFile(filesDir.resolve(MIGRATED_FILE)))
        .firstNotNullOfOrNull { file ->
            runCatching { parsePersistedState(file.readFully().toString(Charsets.UTF_8)) }.getOrNull()
        }

    /** Applies only the difference between two snapshots, atomically. [before] must be what Room holds. */
    suspend fun write(before: PersistedState, after: PersistedState) {
        val changes = stateChanges(before, after)
        if (changes.isEmpty) return
        database.withTransaction { apply(changes, System.currentTimeMillis()) }
        changes.appearance?.let(appearanceStore::save)
    }

    private suspend fun read(): PersistedState = database.withTransaction {
        val dao = dao
        val items = dao.playlistItems().groupBy(PlaylistItemEntity::playlistId, PlaylistItemEntity::trackUri)
        val session = dao.libraryState()
        PersistedState(
            folderUri = session?.folderUri,
            // The order scans produce. Every screen sorts for itself.
            songs = dao.presentTracks().map(TrackEntity::toSongRef).sortedBy { it.title.lowercase() },
            decisions = dao.decisions().mapNotNull { row -> row.decision.toDecision()?.let { row.trackUri to it } }.toMap(),
            swipeOrder = dao.reviewQueue(),
            swipeCursor = session?.swipeCursor ?: 0,
            history = dao.reviewHistory().mapNotNull { row -> row.decision.toDecision()?.let { ReviewEntry(row.trackUri, it) } },
            reviewFolderName = session?.reviewFolderName,
            favorites = dao.favoriteUris().toCollection(LinkedHashSet()),
            playlists = dao.playlists().map { UserPlaylist(it.id, it.name, items[it.id].orEmpty(), it.coverUri) },
            mediaStoreVersion = session?.mediaStoreVersion,
            // Exactly the list last saved, never other missing rows: those may describe a file that
            // once had the URI, and would wrongly vouch for a rejection that arrives there later.
            missingSongs = dao.keptMissingTracks().map(TrackEntity::toSongRef).sortedBy(SongRef::uri),
        ).with(appearanceStore.load())
    }

    private suspend fun apply(changes: StateChanges, now: Long) {
        val dao = dao
        changes.missingSongsRemoved.chunked(SQL_BATCH).forEach { dao.releaseMissingSongs(it) }
        var songs = changes.songs
        changes.library?.let { library ->
            // Compare against the table rather than the previous snapshot, so rows left by an
            // older version or another source can't stay visible to Android Auto.
            val present = dao.presentUris().toHashSet()
            val keep = library.mapTo(hashSetOf(), SongRef::uri)
            present.filterNot(keep::contains).chunked(SQL_BATCH).forEach { dao.markMissing(it) }
            songs = (songs + library.filterNot { it.uri in present }).distinctBy(SongRef::uri)
        }
        songs.forEach { song ->
            val updated = dao.updateSong(
                song.uri, song.fileName, song.title, song.title.lowercase(), song.artist, song.album,
                song.albumGroupKey, song.albumArtist, song.folderName, song.genre, song.durationMs,
                song.trackNumber, song.discNumber, song.edit?.json()?.toString(),
            )
            // Known only from saved state (a restore, or the legacy import): keep it until a scan replaces it.
            if (updated == 0) dao.insertTrack(song.toEntity(SAVED_SOURCE, now))
        }
        // After the library, which may have just marked these rows missing.
        changes.missingSongs.forEach { song ->
            val updated = dao.keepMissingSong(
                song.uri, song.fileName, song.title, song.title.lowercase(), song.artist, song.album,
                song.albumGroupKey, song.albumArtist, song.folderName, song.genre, song.durationMs,
                song.trackNumber, song.discNumber, song.edit?.json()?.toString(),
            )
            if (updated == 0) dao.insertTrack(song.toEntity(SAVED_SOURCE, now).copy(missing = true, keptMissing = true))
        }

        changes.decisions.removed.chunked(SQL_BATCH).forEach { dao.deleteReviewDecisions(it) }
        if (changes.decisions.upserted.isNotEmpty()) {
            dao.putReviewDecisions(changes.decisions.upserted.map { (uri, decision) -> ReviewDecisionEntity(uri, decision.name, now) })
        }

        changes.favoritesRemoved.chunked(SQL_BATCH).forEach { dao.deleteFavorites(it) }
        if (changes.favoritesAdded.isNotEmpty()) dao.putFavorites(changes.favoritesAdded.map { FavoriteEntity(it, now) })

        changes.playlistsRemoved.chunked(SQL_BATCH).forEach { ids ->
            ids.forEach { dao.trimPlaylist(it, 0) }
            dao.deletePlaylists(ids)
        }
        changes.playlists.forEach { (playlist, position, items) ->
            if (dao.updatePlaylist(playlist.id, playlist.name, playlist.coverUri, position, now) == 0) {
                dao.insertPlaylist(PlaylistEntity(playlist.id, playlist.name, now, now, playlist.coverUri, position = position))
            }
            items?.let { edit ->
                dao.trimPlaylist(playlist.id, edit.keep)
                if (edit.tail.isNotEmpty()) dao.putPlaylistItems(edit.tail.mapIndexed { index, uri ->
                    PlaylistItemEntity(playlist.id, uri, edit.keep + index, now)
                })
            }
        }

        changes.queue?.let { edit ->
            dao.trimReviewQueue(edit.keep)
            if (edit.tail.isNotEmpty()) dao.putReviewQueue(edit.tail.mapIndexed { index, uri -> ReviewQueueEntity(edit.keep + index, uri) })
        }
        changes.history?.let { edit ->
            dao.trimReviewHistory(edit.keep)
            if (edit.tail.isNotEmpty()) dao.putReviewHistory(edit.tail.mapIndexed { index, entry ->
                ReviewHistoryEntity(edit.keep + index, entry.uri, entry.decision.name)
            })
        }
        changes.session?.let {
            dao.putLibraryState(LibraryStateEntity(0, it.folderUri, it.mediaStoreVersion, it.reviewFolderName, it.swipeCursor))
        }
    }

    /**
     * One-time import of the pre-Room JSON state. Room becomes exactly what the file described,
     * in one transaction, so a crash part-way leaves the import to be retried in full. The file
     * that Room's v1 schema mirrored was always the source of truth, so it wins every conflict.
     */
    private suspend fun importLegacyJson() = importLock.withLock {
        if (dao.marker(JSON_IMPORT_MARKER) != null) return@withLock
        val backup = File(legacyFile.baseFile.path + ".bak")
        if (!legacyFile.baseFile.exists() && !backup.exists()) {
            dao.putMarker(AppMarkerEntity(JSON_IMPORT_MARKER, "none"))
            return@withLock
        }
        val imported = try {
            // Strict: "{}" or a damaged record would otherwise parse as an empty library, and the
            // diff below would delete the rows Room already holds.
            parsePersistedState(legacyFile.readFully().toString(Charsets.UTF_8), strict = true)
        } catch (error: Exception) {
            // Never import or overwrite a damaged copy. Room's own rows (tracks, and the user data
            // the old version mirrored) are kept, which is more than older versions could recover.
            val kept = filesDir.resolve("swipetune-state.corrupt-${System.currentTimeMillis()}.json")
            val moved = legacyFile.baseFile.renameTo(kept)
            android.util.Log.e("SwipeTune", "Couldn't read saved state", error)
            notice = if (moved) {
                "Your saved library state couldn’t be read, so SwipeTune kept what it could. The damaged copy was kept as ${kept.name}."
            } else {
                "Your saved library state couldn’t be read, so SwipeTune kept what it could."
            }
            dao.putMarker(AppMarkerEntity(JSON_IMPORT_MARKER, "corrupt"))
            return@withLock
        }
        // Idempotent and outside the transaction: a retry rewrites the same values.
        appearanceStore.save(imported.appearance)
        database.withTransaction {
            apply(stateChanges(read(), imported), System.currentTimeMillis())
            dao.putMarker(AppMarkerEntity(JSON_IMPORT_MARKER, System.currentTimeMillis().toString()))
        }
        // Kept, not deleted, so a bug in this release can't lose the only other copy.
        if (!legacyFile.baseFile.renameTo(filesDir.resolve(MIGRATED_FILE))) {
            android.util.Log.w("SwipeTune", "Imported $LEGACY_FILE but couldn't rename it")
        }
    }

    companion object {
        internal fun reportCorruptDatabase(keptAs: String) {
            notice = "Your saved library couldn’t be read, so SwipeTune started fresh. The damaged copy was kept as $keptAs."
        }

        private val importLock = Mutex()
        @Volatile private var notice: String? = null
        internal const val LEGACY_FILE = "swipetune-state.json"
        internal const val MIGRATED_FILE = "swipetune-state.migrated.json"
        internal const val JSON_IMPORT_MARKER = "json_state_import_v2"
        internal const val SAVED_SOURCE = "saved"
        // Older Android SQLite builds only permit 999 bind parameters per statement.
        private const val SQL_BATCH = 900
    }
}

private fun String.toDecision() = ReviewDecision.entries.firstOrNull { it.name == this }

internal class AppearanceStore(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun load(): AppearanceSettings {
        val defaults = AppearanceSettings()
        return AppearanceSettings(
            themeMode = ThemeMode.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: defaults.themeMode,
            dynamicColor = preferences.getBoolean("dynamic_color", defaults.dynamicColor),
            artworkAtmosphere = preferences.getBoolean("artwork_atmosphere", defaults.artworkAtmosphere),
            expressiveMotion = preferences.getBoolean("expressive_motion", defaults.expressiveMotion),
            compactLibraryRows = preferences.getBoolean("compact_rows", defaults.compactLibraryRows),
            albumSort = AlbumSort.entries.firstOrNull { it.name == preferences.getString("album_sort", null) } ?: defaults.albumSort,
        )
    }

    fun save(value: AppearanceSettings) = preferences.edit(commit = true) {
        putString("theme", value.themeMode.name)
        putBoolean("dynamic_color", value.dynamicColor)
        putBoolean("artwork_atmosphere", value.artworkAtmosphere)
        putBoolean("expressive_motion", value.expressiveMotion)
        putBoolean("compact_rows", value.compactLibraryRows)
        putString("album_sort", value.albumSort.name)
    }
}

/** The state.json shape used by 0.7 and earlier, still the format inside backups. */
internal fun encodePersistedState(state: PersistedState): String = JSONObject().apply {
    put("folderUri", state.folderUri ?: "")
    put("songs", state.songs.toJson())
    put("missingSongs", state.missingSongs.toJson())
    put("decisions", JSONObject().apply {
        state.decisions.forEach { (uri, decision) -> put(uri, decision.name) }
    })
    put("swipeOrder", JSONArray(state.swipeOrder))
    put("swipeCursor", state.swipeCursor)
    put("history", JSONArray().apply {
        state.history.forEach { entry ->
            put(JSONObject().put("uri", entry.uri).put("decision", entry.decision.name))
        }
    })
    put("reviewFolderName", state.reviewFolderName ?: "")
    put("favorites", JSONArray(state.favorites.toList()))
    put("playlists", JSONArray().apply {
        state.playlists.forEach { playlist ->
            put(
                JSONObject()
                    .put("id", playlist.id)
                    .put("name", playlist.name)
                    .put("songs", JSONArray(playlist.songUris))
                    .put("coverUri", playlist.coverUri ?: ""),
            )
        }
    })
    put("themeMode", state.themeMode.name)
    put("dynamicColor", state.dynamicColor)
    put("artworkAtmosphere", state.artworkAtmosphere)
    put("expressiveMotion", state.expressiveMotion)
    put("albumSort", state.albumSort.name)
    put("mediaStoreVersion", state.mediaStoreVersion ?: "")
    put("compactLibraryRows", state.compactLibraryRows)
}.toString()

internal fun parsePersistedState(text: String, strict: Boolean = false): PersistedState {
    val root = JSONObject(text)
    if (strict) validateStrict(root)
    val songs = root.optJSONArray("songs").toSongList()
    val decisionsJson = root.optJSONObject("decisions") ?: JSONObject()
    val decisions = buildMap {
        decisionsJson.keys().forEach { uri ->
            runCatching { ReviewDecision.valueOf(decisionsJson.getString(uri)) }
                .getOrNull()?.let { put(uri, it) }
        }
    }
    val history = root.optJSONArray("history").toHistory()
    return PersistedState(
        folderUri = root.optString("folderUri").takeIf(String::isNotBlank),
        songs = songs,
        decisions = decisions,
        swipeOrder = root.optJSONArray("swipeOrder").toStringList(),
        swipeCursor = root.optInt("swipeCursor", 0),
        history = history,
        reviewFolderName = root.optString("reviewFolderName").takeIf(String::isNotBlank),
        favorites = root.optJSONArray("favorites").toStringList().toSet(),
        playlists = root.optJSONArray("playlists").toPlaylists(),
        themeMode = runCatching { ThemeMode.valueOf(root.optString("themeMode", ThemeMode.SYSTEM.name)) }
            .getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = root.optBoolean("dynamicColor", true),
        artworkAtmosphere = root.optBoolean("artworkAtmosphere", true),
        expressiveMotion = root.optBoolean("expressiveMotion", true),
        albumSort = AlbumSort.entries.firstOrNull { it.name == root.optString("albumSort") } ?: AlbumSort.TRACK,
        compactLibraryRows = root.optBoolean("compactLibraryRows", false),
        mediaStoreVersion = root.optString("mediaStoreVersion").takeIf(String::isNotBlank),
        missingSongs = root.optJSONArray("missingSongs").toSongList(),
    )
}

private fun List<SongRef>.toJson() = JSONArray().apply {
    forEach { song ->
        put(JSONObject().apply {
            put("uri", song.uri)
            put("fileName", song.fileName)
            put("title", song.title)
            put("artist", song.artist)
            put("album", song.album)
            put("albumArtist", song.albumArtist)
            put("folderName", song.folderName)
            put("genre", song.genre)
            put("durationMs", song.durationMs)
            put("discNumber", song.discNumber)
            put("trackNumber", song.trackNumber)
            song.edit?.let { put("edit", it.json()) }
        })
    }
}

/**
 * The tolerant parser drops records it can't read, which suits our own file but would let a damaged
 * or foreign import silently replace the library with nothing. Reject anything it would drop.
 */
private fun validateStrict(root: JSONObject) {
    val songs = root.optJSONArray("songs")
    val decisions = root.optJSONObject("decisions")
    require(songs != null && decisions != null) { "This file doesn’t contain SwipeTune library state" }
    repeat(songs.length()) { index ->
        val song = songs.opt(index) as? JSONObject
        require(song != null && song.opt("uri").isNonBlankString() && song.opt("fileName") is String) {
            "Song ${index + 1} in this file is damaged"
        }
    }
    root.optionalArray("missingSongs")?.let { missing ->
        repeat(missing.length()) { index ->
            val song = missing.opt(index) as? JSONObject
            require(song != null && song.opt("uri").isNonBlankString() && song.opt("fileName") is String) {
                "A saved song in this file is damaged"
            }
        }
    }
    decisions.keys().forEach { uri ->
        require(uri.isNotBlank() && decisions.opt(uri).isDecision()) { "A review decision in this file is damaged" }
    }
    root.optionalArray("history")?.let { history ->
        repeat(history.length()) { index ->
            val entry = history.opt(index) as? JSONObject
            require(entry != null && entry.opt("uri").isNonBlankString() && entry.opt("decision").isDecision()) {
                "A review history entry in this file is damaged"
            }
        }
    }
    root.optionalArray("swipeOrder")?.requireStrings("The review queue in this file is damaged")
    root.optionalArray("favorites")?.requireStrings("The favorites in this file are damaged")
    root.optionalArray("playlists")?.let { playlists ->
        repeat(playlists.length()) { index ->
            val playlist = playlists.opt(index) as? JSONObject
            require(playlist != null && playlist.opt("id").isNonBlankString() && playlist.opt("name").isNonBlankString()) {
                "Playlist ${index + 1} in this file is damaged"
            }
            playlist.optionalArray("songs")?.requireStrings("Playlist ${index + 1} in this file is damaged")
        }
    }
}

/** Absent is fine (older exports); present with the wrong type is not. */
private fun JSONObject.optionalArray(key: String): JSONArray? {
    if (isNull(key)) return null
    return requireNotNull(opt(key) as? JSONArray) { "“$key” in this file is damaged" }
}

private fun JSONArray.requireStrings(message: String) =
    repeat(length()) { index -> require(opt(index).isNonBlankString()) { message } }

private fun Any?.isNonBlankString() = (this as? String)?.isNotBlank() == true

private fun Any?.isDecision() = this is String && ReviewDecision.entries.any { it.name == this }

private fun JSONArray?.toSongList(): List<SongRef> = buildList {
    val array = this@toSongList ?: return@buildList
    repeat(array.length()) { index ->
        val item = array.optJSONObject(index) ?: return@repeat
        val uri = item.optString("uri")
        if (uri.isNotBlank()) add(
            SongRef(
                uri = uri,
                fileName = item.optString("fileName", "Unknown track"),
                title = item.optString("title").takeIf(String::isNotBlank)
                    ?: item.optString("fileName", "Unknown track").substringBeforeLast('.'),
                artist = item.optString("artist", "Unknown artist"),
                album = item.optString("album", "Unknown album"),
                folderName = item.optString("folderName", "Music"),
                genre = item.optString("genre", "Uncategorized"),
                durationMs = item.optLong("durationMs", 0),
                discNumber = item.optInt("discNumber", 0),
                trackNumber = item.optInt("trackNumber", 0),
                edit = item.optJSONObject("edit")?.let(SongEdit::read),
                albumArtist = item.optString("albumArtist"),
            ),
        )
    }
}.distinctBy(SongRef::uri)

private fun JSONArray?.toStringList(): List<String> = buildList {
    val array = this@toStringList ?: return@buildList
    repeat(array.length()) { index -> array.optString(index).takeIf(String::isNotBlank)?.let(::add) }
}

private fun JSONArray?.toHistory(): List<ReviewEntry> = buildList {
    val array = this@toHistory ?: return@buildList
    repeat(array.length()) { index ->
        val item = array.optJSONObject(index) ?: return@repeat
        val decision = runCatching { ReviewDecision.valueOf(item.optString("decision")) }.getOrNull()
        val uri = item.optString("uri")
        if (uri.isNotBlank() && decision != null) add(ReviewEntry(uri, decision))
    }
}

private fun JSONArray?.toPlaylists(): List<UserPlaylist> = buildList {
    val array = this@toPlaylists ?: return@buildList
    repeat(array.length()) { index ->
        val item = array.optJSONObject(index) ?: return@repeat
        val id = item.optString("id").takeIf(String::isNotBlank) ?: return@repeat
        val name = item.optString("name").takeIf(String::isNotBlank) ?: return@repeat
        add(UserPlaylist(id, name, item.optJSONArray("songs").toStringList(), item.optString("coverUri").takeIf(String::isNotBlank)))
    }
}.distinctBy(UserPlaylist::id)
