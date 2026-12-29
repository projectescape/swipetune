package dev.swipetune.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.net.URLDecoder

class M3uPlaylistManager(private val context: Context) {
    // Write storage-relative paths: content:// URIs mean nothing to other players or devices.
    fun export(destination: Uri, playlist: UserPlaylist, songs: List<SongRef>) {
        val byUri = songs.associateBy(SongRef::uri)
        val listed = playlist.songUris.mapNotNull(byUri::get)
        val paths = relativePaths(listed)
        val body = buildString {
            appendLine("#EXTM3U")
            listed.forEach { song ->
                appendLine("#EXTINF:${song.durationMs / 1000},${song.artist} - ${song.title}")
                appendLine(paths[song.uri] ?: song.fileName)
            }
        }
        context.contentResolver.openOutputStream(destination, "wt")?.bufferedWriter()?.use { it.write(body) }
            ?: error("Could not write this playlist")
    }

    fun import(source: Uri, songs: List<SongRef>): Pair<String, List<String>> {
        val lines = context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readLines() }
            ?: error("Could not read this playlist")
        val entries = lines.map { it.trim().removePrefix("﻿") }.filter { it.isNotBlank() && !it.startsWith('#') }
        val byUri = songs.associateBy(SongRef::uri)
        // Only resolve library paths when some entry isn't an old SwipeTune URI.
        val matcher by lazy { M3uMatcher(songs, relativePaths(songs)) }
        val matches = entries.asSequence()
            .mapNotNull { entry ->
                byUri[entry]?.uri ?: matcher.match(if (entry.startsWith("content://")) documentPath(Uri.parse(entry)) ?: entry else entry)
            }
            .distinct()
            .toList()
        val name = source.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.ifBlank { "Imported playlist" }
            ?: "Imported playlist"
        return name to matches
    }

    private fun relativePaths(songs: List<SongRef>): Map<String, String> {
        val paths = HashMap<String, String>()
        songs.forEach { song -> documentPath(Uri.parse(song.uri))?.let { paths[song.uri] = it } }
        if (songs.any { it.uri.startsWith("content://media/") }) paths += mediaStorePaths()
        return paths
    }

    // One bulk query; the indexer builds its URIs from the same collection.
    private fun mediaStorePaths(): Map<String, String> = runCatching {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME)
        context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(2) ?: continue
                    val path = M3uPaths.normalize(cursor.getString(1).orEmpty().trimEnd('/') + "/" + name)
                    put(ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(), path)
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyMap())

    private fun documentPath(uri: Uri): String? = runCatching {
        if (!DocumentsContract.isDocumentUri(context, uri)) return null
        M3uPaths.normalize(DocumentsContract.getDocumentId(uri)).ifBlank { null }
    }.getOrNull()
}

/** Pure path handling so the matching rules stay unit-testable without Android. */
internal object M3uPaths {
    private val prefixes = listOf(
        Regex("^[A-Za-z]:/"), // Windows drive
        Regex("^(mnt/)?sdcard/", RegexOption.IGNORE_CASE),
        Regex("^storage/emulated/\\d+/", RegexOption.IGNORE_CASE),
        Regex("^storage/(self/primary|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/", RegexOption.IGNORE_CASE),
        Regex("^(primary|home|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}):"), // SAF document ID volume
    )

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

    /** Appends " (2)", " (3)"… so an import never shadows an existing playlist name. */
    fun uniqueName(name: String, existing: Collection<String>): String {
        val taken = existing.mapTo(hashSetOf()) { it.trim().lowercase() }
        if (name.lowercase() !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it.lowercase() !in taken }
    }
}

/** Resolves M3U entries against the library: relative path suffix, then a unique file name. */
internal class M3uMatcher(songs: List<SongRef>, paths: Map<String, String>) {
    private val bySegments = songs.mapNotNull { song ->
        paths[song.uri]?.lowercase()?.split('/')?.takeIf { it.size > 1 }?.let { song.uri to it }
    }
    private val byFile = songs.groupBy { it.fileName.lowercase() }

    fun match(entry: String): String? {
        val segments = M3uPaths.normalize(entry).lowercase().split('/').filter(String::isNotEmpty)
        if (segments.isEmpty()) return null
        if (segments.size > 1) {
            // Either side may carry extra leading folders (another device's root, a tree's base).
            val candidates = bySegments.mapNotNull { (uri, path) ->
                val shared = minOf(path.size, segments.size)
                if (shared > 1 && path.takeLast(shared) == segments.takeLast(shared)) uri to shared else null
            }
            val best = candidates.maxOfOrNull { it.second }
            candidates.filter { it.second == best }.singleOrNull()?.let { return it.first }
        }
        return byFile[segments.last()]?.singleOrNull()?.uri
    }
}
