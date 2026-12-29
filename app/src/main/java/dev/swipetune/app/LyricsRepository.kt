package dev.swipetune.app

import android.content.Context
import android.net.Uri
import java.security.MessageDigest

data class LyricLine(val timestampMs: Long?, val text: String)

class LyricsRepository(private val context: Context) {
    private val directory = context.filesDir.resolve("lyrics").apply { mkdirs() }

    fun load(trackUri: String): List<LyricLine> {
        val file = directory.resolve("${key(trackUri)}.lrc")
        return if (file.exists()) parse(file.readText()) else emptyList()
    }

    fun import(trackUri: String, source: Uri): List<LyricLine> {
        val text = context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read this lyrics file")
        val parsed = parse(text)
        require(parsed.isNotEmpty()) { "This lyrics file is empty" }
        directory.resolve("${key(trackUri)}.lrc").writeText(text)
        return parsed
    }

    fun parse(text: String): List<LyricLine> = parseLrc(text)

    /**
     * Re-keys lyrics after saved song URIs were remapped to this device's files. Reads every
     * source first so chains (a→b while b→c) can't overwrite a file that still has to move.
     */
    fun move(moves: Map<String, String>) {
        val texts = moves.mapNotNull { (from, to) ->
            directory.resolve("${key(from)}.lrc").takeIf { it.exists() }?.let { Triple(it, to, it.readText()) }
        }
        texts.forEach { (file, _, _) -> file.delete() }
        texts.forEach { (_, to, text) ->
            val target = directory.resolve("${key(to)}.lrc")
            if (!target.exists()) target.writeText(text)
        }
    }

    /** Lyrics files keyed by name, for portable backups. Names are opaque hashes of song URIs. */
    fun exportAll(): Map<String, ByteArray> = directory.listFiles { file -> file.name.matches(LYRICS_FILE) }
        .orEmpty().associate { it.name to it.readBytes() }

    fun restoreAll(files: Map<String, ByteArray>) {
        files.forEach { (name, bytes) -> if (name.matches(LYRICS_FILE)) directory.resolve(name).writeBytes(bytes) }
    }

    private fun key(uri: String): String = MessageDigest.getInstance("SHA-256")
        .digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }

}

private val LYRICS_FILE = Regex("[0-9a-f]{64}\\.lrc")
private val TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
// Only the standard LRC ID tags. A plain bracketed heading such as "[Verse: Singer A]" is a lyric.
private val ID_TAG = Regex("\\[(ar|al|ti|au|lr|length|by|offset|re|tool|ve|version|la|#):(.*)]", RegexOption.IGNORE_CASE)

/**
 * Parses LRC lyrics: repeated timestamps (`[00:12.00][01:30.00]Chorus`) give one line per
 * timestamp, ID tags such as `[ar:Artist]` are not shown as lyrics, and `[offset:+500]`
 * (milliseconds, positive = show earlier) shifts every timestamp.
 */
internal fun parseLrc(text: String): List<LyricLine> {
    var offsetMs = 0L
    val lines = mutableListOf<LyricLine>()
    for (raw in text.lineSequence()) {
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.isBlank()) continue
        ID_TAG.matchEntire(line)?.let { tag ->
            if (tag.groupValues[1].equals("offset", ignoreCase = true)) {
                tag.groupValues[2].trim().removePrefix("+").toLongOrNull()?.let { offsetMs = it }
            }
            continue
        }
        var rest = line
        val stamps = mutableListOf<Long>()
        while (true) {
            val match = TIMESTAMP.matchAt(rest, 0) ?: break
            val minutes = match.groupValues[1].toLong()
            val seconds = match.groupValues[2].toLong()
            val fraction = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0
            stamps += (minutes * 60 + seconds) * 1000 + fraction
            rest = rest.substring(match.range.last + 1).trimStart()
        }
        if (rest.isBlank()) continue
        if (stamps.isEmpty()) lines += LyricLine(null, rest)
        else stamps.forEach { lines += LyricLine(it, rest) }
    }
    return lines
        .map { line -> line.timestampMs?.let { line.copy(timestampMs = (it - offsetMs).coerceAtLeast(0)) } ?: line }
        .sortedWith(compareBy(nullsLast()) { it.timestampMs })
}
