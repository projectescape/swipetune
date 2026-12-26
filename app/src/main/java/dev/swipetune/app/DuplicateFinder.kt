package dev.swipetune.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

internal enum class MatchKind { EXACT, AUDIO, VERSION, TAGS }

internal data class Comparison(
    val left: AudioEvidence,
    val right: AudioEvidence,
    val kind: MatchKind,
    val overlap: Int,
    val recommended: String? = null,
) {
    val key get() = listOf(left.uri, right.uri).sorted().joinToString("\n")
    val keepKey get() = pairKey(left, right)
}

private fun pairKey(a: AudioEvidence, b: AudioEvidence) =
    "keep-pair/" + listOf(a, b).sortedBy { it.uri }.joinToString("\n") { it.uri + "|" + it.stamp }

internal data class ScanProgress(
    val stage: String = "", val current: Int = 0, val total: Int = 0, val skipped: Int = 0,
    val results: List<Comparison> = emptyList(), val complete: Boolean = false,
)

private const val DURATION_WINDOW_MS = 3500L

/** Consume songs in ascending duration order. Each pair belongs to its later song. */
internal class ComparisonWindow {
    private val nearby = ArrayDeque<AudioEvidence>()
    private val outsideBySize = mutableMapOf<Long, MutableList<AudioEvidence>>()

    fun add(song: AudioEvidence, evict: (String) -> Unit): List<AudioEvidence> {
        while (nearby.isNotEmpty() && song.durationMs - nearby.first().durationMs > DURATION_WINDOW_MS) {
            val old = nearby.removeFirst()
            evict(old.uri)
            outsideBySize.getOrPut(old.bytes) { mutableListOf() }.add(old)
        }
        val candidates = nearby + outsideBySize[song.bytes].orEmpty()
        if (song.durationMs > 0) nearby.addLast(song)
        else outsideBySize.getOrPut(song.bytes) { mutableListOf() }.add(song)
        return candidates
    }
}

internal object DuplicateFinder {
    private val editions = Regex("\\b(live|remix|mix|remaster(?:ed)?|edit|version|acoustic|instrumental|karaoke|demo|mono|stereo|extended|reprise|clean|explicit)\\b")

    fun sameTags(a: SongRef, b: SongRef): Boolean {
        val title = musicKey(a.title)
        val artist = musicKey(a.artist)
        return title.isNotEmpty() && artist.isNotEmpty() && artist != "unknown artist" &&
            title == musicKey(b.title) && artist == musicKey(b.artist)
    }

    private fun intersects(a: String, b: String) = a.isNotBlank() && b.isNotBlank() &&
        a.split(',').any { it in b.split(',') }

    fun compare(a: SongRef, b: SongRef, x: AudioEvidence, y: AudioEvidence,
                exact: Boolean, overlap: Int?): Comparison? {
        if (x.uri == y.uri) return null
        if (exact) return Comparison(x, y, MatchKind.EXACT, 100)
        val sameId = intersects(x.recordings, y.recordings) || intersects(x.isrcs, y.isrcs)
        if (overlap != null && overlap < 75 && !sameId) return null
        val conflict = x.isrcs.isNotBlank() && y.isrcs.isNotBlank() && !intersects(x.isrcs, y.isrcs) ||
            x.recordings.isNotBlank() && y.recordings.isNotBlank() && !intersects(x.recordings, y.recordings)
        val differentEdition by lazy(LazyThreadSafetyMode.NONE) {
            val left = musicKey(a.title)
            val right = musicKey(b.title)
            left != right && (editions.containsMatchIn(left) || editions.containsMatchIn(right))
        }
        val close = x.durationMs > 0 && y.durationMs > 0 && abs(x.durationMs - y.durationMs) <= DURATION_WINDOW_MS
        // A second of encoder padding takes a disproportionate share of a short
        // fingerprint. Require almost the entire shorter print and very little excess.
        val excessMs = abs(x.durationMs - y.durationMs)
        val comparedMs = (maxOf(x.durationMs, y.durationMs) - 2660L).coerceAtLeast(0)
        val padded = overlap != null && overlap >= 90 && comparedMs >= 10_000 &&
            excessMs in 1..1200 && comparedMs * (100 - overlap) / 100 <= excessMs + 300
        val kind = when {
            overlap != null && (overlap >= 95 || padded) && close && !conflict && !differentEdition -> MatchKind.AUDIO
            (overlap ?: 0) >= 75 || sameId -> MatchKind.VERSION
            overlap == null && close && sameTags(a, b) && !conflict -> MatchKind.TAGS
            else -> return null
        }
        return Comparison(x, y, kind, overlap ?: 0, if (kind == MatchKind.AUDIO) suggest(x, y) else null)
    }

    // Only compare bitrates inside one codec and channel layout. Container extensions say little.
    private fun suggest(x: AudioEvidence, y: AudioEvidence): String? {
        if (x.channels <= 0 || x.channels != y.channels || x.sampleRate <= 0 || x.sampleRate != y.sampleRate) return null
        val lossless = setOf("audio/flac", "audio/raw", "audio/alac")
        val lossy = setOf("audio/mpeg", "audio/mp4a-latm", "audio/opus", "audio/vorbis")
        return when {
            x.codec in lossless && y.codec in lossy -> x.uri
            y.codec in lossless && x.codec in lossy -> y.uri
            x.codec in lossy && x.codec == y.codec && minOf(x.bitrate, y.bitrate) > 0 &&
                abs(x.bitrate - y.bitrate) >= 32 -> if (x.bitrate > y.bitrate) x.uri else y.uri
            else -> null
        }
    }

    suspend fun scan(songs: List<SongRef>, inspector: AudioInspector, kept: Set<String> = emptySet(), progress: (ScanProgress) -> Unit): ScanProgress {
        val job = currentCoroutineContext()
        val byUri = songs.associateBy(SongRef::uri)
        val missing = hashSetOf<String>()
        val tags = mutableListOf<AudioEvidence>()
        val results = mutableListOf<Comparison>()
        fun update(label: String, index: Int, total: Int) {
            job.ensureActive()
            if (total <= 100 || label.startsWith("Comparing") || index % 10 == 0 || index + 1 == total)
                progress(ScanProgress(label, index, total, missing.size))
        }
        byUri.values.forEachIndexed { i, song ->
            update("Reading song details", i, byUri.size)
            try { tags += inspector.read(song) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { missing += song.uri }
        }
        val sorted = tags.sortedBy { it.durationMs }
        val window = ComparisonWindow()
        val prints = mutableMapOf<String, IntArray?>()
        suspend fun fingerprint(row: AudioEvidence): IntArray? {
            if (row.uri in prints) return prints[row.uri]
            val words = try { inspector.read(byUri.getValue(row.uri), audio = true).words() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { missing += row.uri; null }
            prints[row.uri] = words
            return words
        }
        // Compare each new track to earlier candidates. A group of equal durations
        // should not require decoding the entire group before progress can advance.
        sorted.forEachIndexed { index, y ->
            update("Comparing audio", index, sorted.size)
            val b = byUri.getValue(y.uri)
            for (x in window.add(y) { prints.remove(it) }) {
                job.ensureActive()
                if (kept.isNotEmpty() && pairKey(x, y) in kept) continue
                val a = byUri.getValue(x.uri)
                val exact = x.bytes == y.bytes && try { inspector.sameBytes(a, b) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { false }
                val overlap = if (!exact && x.durationMs > 0 && abs(x.durationMs - y.durationMs) <= DURATION_WINDOW_MS)
                    fingerprint(x)?.let { left -> fingerprint(y)?.let { right -> AudioPrint.overlap(left, right) } }
                else null
                compare(a, b, x, y, exact, overlap)?.let { results += it }
                if (results.size >= 500) break
            }
            if (results.size >= 500) return ScanProgress("First 500 pairs", index + 1, sorted.size, missing.size, results, true)
        }
        return ScanProgress("Scan complete", songs.size, songs.size, missing.size, results.sortedBy { it.kind }, true)
    }
}
