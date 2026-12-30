package dev.swipetune.app

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject

class SessionStore(context: Context) {
    private val file = AtomicFile(context.filesDir.resolve("swipetune-state.json"))

    /** Set when the saved state could not be read and was moved aside instead of overwritten. */
    var recoveryNotice: String? = null
        private set

    fun load(): PersistedState {
        if (!file.baseFile.exists()) return PersistedState()
        return try {
            parsePersistedState(file.readFully().toString(Charsets.UTF_8))
        } catch (error: Exception) {
            // Never let the next save silently overwrite the only copy of the user's library state.
            val kept = file.baseFile.resolveSibling("swipetune-state.corrupt-${System.currentTimeMillis()}.json")
            val moved = file.baseFile.renameTo(kept)
            android.util.Log.e("SwipeTune", "Couldn't read saved state", error)
            recoveryNotice = if (moved) {
                "Your saved library state couldn’t be read, so SwipeTune started fresh. The damaged copy was kept as ${kept.name}."
            } else {
                "Your saved library state couldn’t be read, so SwipeTune started fresh."
            }
            PersistedState()
        }
    }

    fun save(state: PersistedState) {
        val output = file.startWrite()
        try {
            output.write(encodePersistedState(state).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    fun exportJson(): String = if (file.baseFile.exists()) {
        file.readFully().toString(Charsets.UTF_8)
    } else {
        save(PersistedState())
        file.readFully().toString(Charsets.UTF_8)
    }

    fun importJson(json: String): PersistedState {
        // Validate fully before replacing anything: an unrelated or truncated file must not wipe the library.
        val parsed = parsePersistedState(json, strict = true)
        val output = file.startWrite()
        try {
            output.write(json.toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
        return parsed
    }
}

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
}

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
}
