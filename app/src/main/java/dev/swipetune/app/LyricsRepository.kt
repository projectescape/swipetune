package dev.swipetune.app

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class LyricLine(val timestampMs: Long?, val text: String)

class LyricsRepository(private val context: Context) {
    private val files = LyricsFiles(context.filesDir.resolve("lyrics"))
    private val directory = files.directory

    fun load(trackUri: String): List<LyricLine> {
        val file = directory.resolve(lyricsFileName(trackUri))
        return if (file.exists()) parse(file.readText()) else emptyList()
    }

    fun import(trackUri: String, source: Uri): List<LyricLine> {
        val text = context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read this lyrics file")
        val parsed = parse(text)
        require(parsed.isNotEmpty()) { "This lyrics file is empty" }
        directory.mkdirs()
        directory.resolve(lyricsFileName(trackUri)).writeText(text)
        return parsed
    }

    fun parse(text: String): List<LyricLine> = parseLrc(text)

    /** Re-keys lyrics after saved song URIs were remapped to this device's files (see [LyricsFiles.move]). */
    fun move(moves: Map<String, String>) = files.move(moves)

    /**
     * Re-keys lyrics after a scan matched the saved library to this device's files. [verified] is
     * the scan's verified matches, or null when the saved IDs already belong to this device. After a
     * restore only the backup's own lyrics follow the matches: this device's files already use its IDs.
     */
    fun followMatches(verified: Map<String, String>?, firstMatch: Boolean) {
        if (files.hasRestored()) files.applyRestored(verified)
        else if (verified != null && firstMatch) files.move(verified.filterKeys { verified[it] != it })
    }

    /** Lyrics files keyed by name, for portable backups. Names are opaque hashes of song URIs. */
    fun exportAll(): Map<String, ByteArray> = directory.listFiles { file -> file.name.matches(LYRICS_FILE) }
        .orEmpty().associate { it.name to it.readBytes() }

    /** Writes a backup's lyrics aside; nothing is visible until [LyricsFiles.RestoreStage.publish]. */
    internal fun stageRestore(files: Map<String, ByteArray>) = this.files.stageRestore(files)
}

internal fun lyricsFileName(uri: String): String = MessageDigest.getInstance("SHA-256")
    .digest(uri.toByteArray()).joinToString("", postfix = ".lrc") { "%02x".format(it) }

/**
 * The lyrics files, keyed by a hash of the song URI. A restored backup's lyrics wait in a separate
 * directory, still under the backup's keys, until the scan that matches the restored songs to this
 * device's files says where they belong ([applyRestored]).
 */
internal class LyricsFiles(
    val directory: File,
    private val write: (File, ByteArray) -> Unit = { file, bytes -> file.writeBytes(bytes) },
) {
    private val restored = directory.resolveSibling("${directory.name}-restored")
    private val staging = directory.resolveSibling("${directory.name}-restore-staging")
    private val previous = directory.resolveSibling("${directory.name}-restored-previous")

    /**
     * Re-keys lyrics files. Every source is read first, so chains and swaps work. A target that
     * already has lyrics gets the moved ones: the match says that song now lives there. Sources are
     * deleted only after every replacement is committed.
     */
    fun move(moves: Map<String, String>) {
        val sources = moves.mapNotNull { (from, to) ->
            directory.resolve(lyricsFileName(from)).takeIf(File::isFile)?.let { Triple(it.name, lyricsFileName(to), it.readBytes()) }
        }
        replace(sources.associate { (_, to, bytes) -> to to bytes }, sources.map { it.first })
    }

    fun hasRestored() = restored.isDirectory

    /**
     * Publishes a restored backup's lyrics: each file whose key [verified] maps is written to its
     * match (null keeps every key, for IDs already belonging to this device), replacing this device's
     * copy for that song. Lyrics of songs the scan didn't match, and this device's other files, stay
     * as they are.
     */
    fun applyRestored(verified: Map<String, String>?) {
        val incoming = restored.listFiles { file -> file.name.matches(LYRICS_FILE) }.orEmpty().associateBy(File::getName)
        val writes = if (verified == null) incoming.mapValues { it.value.readBytes() }
        else verified.entries.mapNotNull { (from, to) -> incoming[lyricsFileName(from)]?.let { lyricsFileName(to) to it.readBytes() } }.toMap()
        replace(writes, emptyList())
        restored.deleteRecursively()
    }

    fun stageRestore(files: Map<String, ByteArray>): RestoreStage {
        staging.deleteRecursively()
        try {
            if (!staging.mkdirs()) throw IOException("Couldn't prepare the restored lyrics")
            files.forEach { (name, bytes) -> if (name.matches(LYRICS_FILE)) write(staging.resolve(name), bytes) }
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
        return RestoreStage()
    }

    /** A backup's lyrics, written aside. [publish] makes them the pending restore; [rollback] undoes that. */
    inner class RestoreStage internal constructor() {
        private var published = false

        fun publish() {
            previous.deleteRecursively()
            if (restored.exists() && !restored.renameTo(previous)) throw IOException("Couldn't replace the restored lyrics")
            if (!staging.renameTo(restored)) {
                previous.renameTo(restored)
                throw IOException("Couldn't publish the restored lyrics")
            }
            published = true
        }

        /** Puts back the restore that was pending before [publish]. */
        fun rollback() {
            if (!published) return
            restored.deleteRecursively()
            previous.renameTo(restored)
            published = false
        }

        /** Removes the staged files and the recovery copy. */
        fun finish() {
            staging.deleteRecursively()
            previous.deleteRecursively()
        }
    }

    /**
     * Writes [contents] (file name to bytes) beside their targets, then renames each over its target,
     * then deletes [removed] files that weren't rewritten. A failure removes the staged files and puts
     * back every target already replaced, so no lyrics are lost.
     */
    private fun replace(contents: Map<String, ByteArray>, removed: Collection<String>) {
        if (contents.isEmpty() && removed.isEmpty()) return
        directory.mkdirs()
        val staged = LinkedHashMap<String, File>()
        try {
            contents.forEach { (name, bytes) ->
                val temp = directory.resolve("$name.tmp")
                staged[name] = temp
                write(temp, bytes)
            }
            val replaced = mutableListOf<Pair<File, ByteArray?>>()
            try {
                staged.forEach { (name, temp) ->
                    val target = directory.resolve(name)
                    val before = target.takeIf(File::isFile)?.readBytes()
                    if (!temp.renameTo(target)) throw IOException("Couldn't replace lyrics file $name")
                    replaced += target to before
                }
            } catch (error: Exception) {
                replaced.asReversed().forEach { (target, before) ->
                    runCatching { if (before == null) target.delete() else target.writeBytes(before) }
                }
                throw error
            }
        } finally {
            staged.values.forEach(File::delete)
        }
        removed.filterNot(contents::containsKey).forEach { directory.resolve(it).delete() }
    }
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
