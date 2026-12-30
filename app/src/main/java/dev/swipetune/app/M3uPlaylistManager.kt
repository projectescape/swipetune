package dev.swipetune.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.net.URLDecoder

class M3uPlaylistManager(private val context: Context) {
    // Write paths relative to the playlist's folder: content:// URIs mean nothing to other players or devices.
    fun export(destination: Uri, playlist: UserPlaylist, songs: List<SongRef>) {
        val byUri = songs.associateBy(SongRef::uri)
        val listed = playlist.songUris.mapNotNull(byUri::get)
        val locations = locations(listed)
        val playlistLocation = location(destination)
        var rootRelative = playlistLocation == null
        val entries = listed.map { song ->
            val location = locations[song.uri] ?: return@map song.fileName
            playlistLocation?.let { M3uPaths.relativeTo(location, it) }
                ?: location.path.also { rootRelative = true }
        }
        val body = M3uPaths.body(
            listed.mapIndexed { index, song -> "${song.durationMs / 1000},${song.artist} - ${song.title}" to entries[index] },
            rootRelative,
        )
        context.contentResolver.openOutputStream(destination, "wt")?.bufferedWriter()?.use { it.write(body) }
            ?: error("Could not write this playlist")
    }

    fun import(source: Uri, songs: List<SongRef>): Pair<String, List<String>> {
        val lines = context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readLines() }
            ?: error("Could not read this playlist")
        val byUri = songs.associateBy(SongRef::uri)
        val playlistLocation by lazy { location(source) }
        // Only resolve library paths when some entry isn't an old SwipeTune URI.
        val matcher by lazy { M3uMatcher(songs, locations(songs).mapValues { it.value.path }) }
        val matches = M3uPaths.resolveEntries(lines) { entry ->
            byUri[entry]?.uri ?: if (entry.startsWith("content://")) {
                matcher.match(documentLocation(Uri.parse(entry))?.path ?: entry)
            } else {
                matcher.matchRelative(entry, playlistLocation)
            }
        }
        val name = source.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.ifBlank { "Imported playlist" }
            ?: "Imported playlist"
        return name to matches
    }

    private fun locations(songs: List<SongRef>): Map<String, M3uPaths.Location> {
        val locations = HashMap<String, M3uPaths.Location>()
        songs.forEach { song -> documentLocation(Uri.parse(song.uri))?.let { locations[song.uri] = it } }
        if (songs.any { it.uri.startsWith("content://media/") }) locations += mediaStoreLocations(null)
        return locations
    }

    private fun location(uri: Uri): M3uPaths.Location? =
        documentLocation(uri) ?: if (uri.authority == MediaStore.AUTHORITY) mediaStoreLocations(uri)[uri.toString()] else null

    // With no item, one bulk query over the audio collection; the indexer builds its URIs from the same collection.
    private fun mediaStoreLocations(item: Uri?): Map<String, M3uPaths.Location> = runCatching {
        val collection = item ?: MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.VOLUME_NAME,
        )
        context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(2) ?: continue
                    val path = M3uPaths.normalize(cursor.getString(1).orEmpty().trimEnd('/') + "/" + name)
                    val volume = M3uPaths.mediaStoreVolume(cursor.getString(3))
                    val key = item?.toString() ?: ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                    put(key, M3uPaths.Location(volume, path))
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyMap())

    private fun documentLocation(uri: Uri): M3uPaths.Location? = runCatching {
        if (!DocumentsContract.isDocumentUri(context, uri)) return null
        M3uPaths.documentLocation(DocumentsContract.getDocumentId(uri))
    }.getOrNull()
}

/** Pure path handling so the matching rules stay unit-testable without Android. */
internal object M3uPaths {
    /** A file on a storage volume; [path] is relative to that volume's root. */
    data class Location(val volume: String, val path: String)

    const val ROOT_RELATIVE_NOTE =
        "# Paths are relative to the storage root; place this playlist at the top level of the device storage."

    private val volumeId = Regex("^(primary|home|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}):(.*)$")
    private val storageVolume =
        Regex("^/?storage/(emulated/\\d+|self/primary|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.*)$", RegexOption.IGNORE_CASE)
    private val prefixes = listOf(
        Regex("^[A-Za-z]:/"), // Windows drive
        Regex("^(mnt/)?sdcard/", RegexOption.IGNORE_CASE),
        Regex("^storage/emulated/\\d+/", RegexOption.IGNORE_CASE),
        Regex("^storage/(self/primary|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/", RegexOption.IGNORE_CASE),
        Regex("^(primary|home|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}):"), // SAF document ID volume
    )

    /** Playlist entries: non-blank, non-comment lines, with a UTF-8 byte order mark removed. */
    fun entries(lines: List<String>): List<String> =
        lines.map { it.trim().removePrefix("\uFEFF").trim() }.filter { it.isNotBlank() && !it.startsWith('#') }

    /** Playlist text; each item is an `#EXTINF` payload and its path. */
    fun body(items: List<Pair<String, String>>, rootRelative: Boolean): String = buildString {
        appendLine("#EXTM3U")
        if (rootRelative) appendLine(ROOT_RELATIVE_NOTE)
        items.forEach { (info, path) ->
            appendLine("#EXTINF:$info")
            appendLine(entryLine(path))
        }
    }

    /** A path line; `#1.mp3` would read as a comment, so it is written `./#1.mp3`. */
    fun entryLine(path: String): String = if (path.startsWith('#')) "./$path" else path

    /** Resolves entries in file order, keeping repeats: a playlist may list a track more than once. */
    fun resolveEntries(lines: List<String>, resolve: (String) -> String?): List<String> = entries(lines).mapNotNull(resolve)

    fun normalize(entry: String): String {
        var path = entry.trim().replace('\\', '/')
        if (path.startsWith("file:", true)) {
            // file:// URIs are percent-encoded; keep a literal '+' intact.
            path = runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
                .replaceFirst(Regex("^file:(//)?", RegexOption.IGNORE_CASE), "")
        }
        var previous: String
        do {
            previous = path
            path = path.trimStart('/')
            while (path.startsWith("./") || path.startsWith("../")) path = path.substringAfter('/').trimStart('/')
            prefixes.forEach { path = it.replaceFirst(path, "") }
        } while (path != previous)
        return path.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
    }

    /** Reads a SAF document ID such as `primary:Playlists/Mix.m3u8` or `raw:/storage/emulated/0/Download/x.m3u8`. */
    fun documentLocation(documentId: String): Location? {
        if (documentId.startsWith("raw:")) {
            val match = storageVolume.find(documentId.removePrefix("raw:")) ?: return null
            val volume = match.groupValues[1].lowercase().let { if ('-' in it) it else "primary" }
            return Location(volume, normalize(match.groupValues[2])).takeIf { it.path.isNotEmpty() }
        }
        val match = volumeId.find(documentId) ?: return null
        val (volume, path) = match.destructured
        return when (volume) {
            "primary" -> Location("primary", normalize(path))
            "home" -> Location("primary", normalize("Documents/$path")) // the "Documents" root
            else -> Location(volume.lowercase(), normalize(path))
        }.takeIf { it.path.isNotEmpty() }
    }

    /** MediaStore names the primary volume `external_primary`, and others by their lowercase UUID. */
    fun mediaStoreVolume(name: String?): String = when (val volume = name.orEmpty().lowercase()) {
        "", "external", "external_primary" -> "primary"
        else -> volume
    }

    /** [target] written relative to the folder holding [playlist], or null when they're on different volumes. */
    fun relativeTo(target: Location, playlist: Location): String? {
        if (!target.volume.equals(playlist.volume, ignoreCase = true)) return null
        val from = playlist.path.split('/').filter(String::isNotEmpty).dropLast(1)
        val to = target.path.split('/').filter(String::isNotEmpty)
        if (to.isEmpty()) return null
        var common = 0
        while (common < from.size && common < to.size - 1 && from[common].equals(to[common], ignoreCase = true)) common++
        return (List(from.size - common) { ".." } + to.drop(common)).joinToString("/")
    }

    /**
     * Resolves a relative entry against the folder holding [playlist], giving a volume-relative path.
     * Returns null for absolute or foreign entries, an unknown playlist location, or `..` past the root.
     */
    fun resolve(entry: String, playlist: Location?): String? {
        if (playlist == null) return null
        val path = entry.trim().replace('\\', '/')
        if (path.isEmpty() || path.startsWith('/') || ':' in path) return null
        val segments = playlist.path.split('/').filter(String::isNotEmpty).dropLast(1).toMutableList()
        path.split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeAt(segments.lastIndex)
                else -> segments += segment
            }
        }
        return segments.joinToString("/").ifEmpty { null }
    }

    /** Appends " (2)", " (3)"… so an import never shadows an existing playlist name. */
    fun uniqueName(name: String, existing: Collection<String>): String {
        val taken = existing.mapTo(hashSetOf()) { it.trim().lowercase() }
        if (name.lowercase() !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it.lowercase() !in taken }
    }
}

/** Resolves M3U entries against the library: a unique file name, else the unique longest run of matching folders. */
internal class M3uMatcher(songs: List<SongRef>, paths: Map<String, String>) {
    private class Candidate(val uri: String, val folders: List<String>)

    // Lowercased file name -> tracks, each with its folders nearest-first.
    private val byFile: Map<String, List<Candidate>> = songs.groupBy(
        { song -> paths[song.uri]?.substringAfterLast('/')?.lowercase() ?: song.fileName.lowercase() },
        { song -> Candidate(song.uri, paths[song.uri]?.lowercase()?.split('/')?.dropLast(1)?.asReversed().orEmpty()) },
    )

    /** "../Music/x.mp3" is relative to the playlist; root-relative and foreign paths fall back to suffix matching. */
    fun matchRelative(entry: String, playlist: M3uPaths.Location?): String? =
        M3uPaths.resolve(entry, playlist)?.let(::match) ?: match(entry)

    fun match(entry: String): String? {
        val segments = M3uPaths.normalize(entry).lowercase().split('/').filter(String::isNotEmpty)
        if (segments.isEmpty()) return null
        val candidates = byFile[segments.last()] ?: return null
        candidates.singleOrNull()?.let { return it.uri }
        // Several tracks share the name: count folders that agree walking back from the file, so either
        // side may carry extra leading folders (another device's root, a tree's base).
        val folders = segments.dropLast(1).asReversed()
        val scored = candidates.map { candidate ->
            candidate to folders.zip(candidate.folders).takeWhile { (a, b) -> a == b }.size
        }
        val best = scored.maxOf { it.second }
        if (best == 0) return null
        return scored.filter { it.second == best }.singleOrNull()?.first?.uri
    }
}
