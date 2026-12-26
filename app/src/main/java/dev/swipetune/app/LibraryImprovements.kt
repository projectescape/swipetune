package dev.swipetune.app

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class ImprovePage { CLOSED, HOME, SONGS, PAIRS, DETAILS, BATCH }
internal enum class SongFilter { ALL, INCOMPLETE, COVER, EDITED, ACCEPTED }
internal data class Suggestion(val song: SongRef, val stamp: String, val result: MusicRecording)
internal data class ImprovementState(
    val page: ImprovePage = ImprovePage.CLOSED,
    val filter: SongFilter = SongFilter.ALL,
    val uri: String? = null, val tags: AudioEvidence? = null,
    val busy: String = "", val message: String = "",
    val scan: ScanProgress? = null,
    val missingArt: Set<String>? = null,
    val results: List<MusicRecording> = emptyList(),
    val enriching: Boolean = false,
    val selected: MusicRecording? = null,
    val editions: List<Edition> = emptyList(),
    val positions: List<Edition> = emptyList(),
    val preview: Bitmap? = null,
    val linked: Boolean = false, val link: LinkCode? = null,
    val batch: List<Suggestion> = emptyList(),
)

internal class LibraryImprovements(
    private val context: Context, private val scope: CoroutineScope, private val library: StateFlow<AppUiState>,
    private val applyEdits: (Map<String, SongRef>) -> Unit,
) {
    private val current = MutableStateFlow(ImprovementState())
    val state = current.asStateFlow()
    private val inspector = AudioInspector(context)
    private val libraryDao = SwipeTuneDatabase.get(context).libraryDao()
    private val mb = MusicBrainz()
    private val acoust = AcoustId(context)
    private var task: Job? = null
    private var enrichment: Job? = null
    private val covers = object : android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing = android.util.LruCache<String, Boolean>(96)
    private val coverLocks = List(3) { Mutex() }

    suspend fun thumbnail(source: CoverSource): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${source.group}:${source.id}"
        coverLocks[Math.floorMod(key.hashCode(), coverLocks.size)].withLock {
            covers.get(key)?.let { return@withLock it }
            if (missing.get(key) != null) return@withLock null
            try {
                mb.cover(source.id, group = source.group, thumbnail = true).also { covers.put(key, it) }
            } catch (e: CancellationException) { throw e }
            catch (_: LookupFailure) { missing.put(key, true); null }
            catch (_: Exception) { null }
        }
    }
    private var returnPage = ImprovePage.CLOSED

    fun home() { current.value = ImprovementState(page = ImprovePage.HOME) }
    fun showSongs(filter: SongFilter) {
        current.update { it.copy(page = ImprovePage.SONGS, filter = filter, message = "") }
        if (filter == SongFilter.COVER) work("Checking covers") {
            val missing = hashSetOf<String>()
            val songs = library.value.visibleSongs
            songs.forEachIndexed { i, song ->
                currentCoroutineContext().ensureActive()
                if (i % 10 == 0) current.update { it.copy(busy = "Checking covers · $i of ${songs.size}") }
                if (song.edit?.cover != null && context.filesDir.resolve("cover-${song.edit.cover}.jpg").exists()) return@forEachIndexed
                runCatching {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(context, song.uri.toUri())
                        if (reader.embeddedPicture == null) missing += song.uri
                    } finally { reader.release() }
                }
            }
            publish { it.copy(missingArt = missing) }
        }
    }

    fun details(song: SongRef) {
        enrichment?.cancel()
        task?.cancel()
        if (current.value.page != ImprovePage.DETAILS) returnPage = current.value.page
        current.value = ImprovementState(page = ImprovePage.DETAILS, uri = song.uri, filter = current.value.filter,
            missingArt = current.value.missingArt, scan = current.value.scan)
        work("Reading tags") {
            val tags = inspector.read(song)
            val connected = BuildConfig.ACOUSTID_CLIENT.isNotEmpty() && acoust.connected()
            publish { it.copy(tags = tags, linked = connected) }
        }
    }

    fun cancel() {
        enrichment?.cancel()
        task?.cancel()
        current.update { it.copy(busy = "", enriching = false, link = null, message = "Canceled") }
    }

    fun back(message: String = "") {
        cancel()
        val old = current.value
        val page = when (old.page) {
            ImprovePage.PAIRS -> ImprovePage.HOME
            ImprovePage.SONGS -> if (old.filter == SongFilter.ACCEPTED) ImprovePage.CLOSED else ImprovePage.HOME
            ImprovePage.BATCH -> ImprovePage.SONGS
            ImprovePage.DETAILS -> returnPage
            else -> ImprovePage.CLOSED
        }
        current.value = ImprovementState(page = page, message = message, filter = old.filter, scan = old.scan, missingArt = old.missingArt)
    }

    private suspend fun publish(change: (ImprovementState) -> ImprovementState) = withContext(Dispatchers.Main.immediate) {
        current.update(change)
    }

    private fun work(label: String, block: suspend () -> Unit) {
        if (current.value.busy.isNotEmpty()) return
        current.update { it.copy(busy = label, message = "") }
        task = scope.launch {
            try { withContext(Dispatchers.IO) { block() } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when (e) {
                    is LookupFailure, is IllegalStateException -> e.message ?: "Couldn’t read this song."
                    is java.io.IOException -> "Couldn’t connect. Check your network and try again."
                    else -> "Couldn’t finish. Try another song or a text search."
                }
                current.update { it.copy(message = message) }
            } finally {
                if (isActive) current.update { it.copy(busy = "", link = null) }
            }
        }
    }

    fun scan() {
        current.update { it.copy(page = ImprovePage.PAIRS, scan = null) }
        val input = library.value.visibleSongs
        work("Scanning") {
            val scan = DuplicateFinder.scan(input, inspector, libraryDao.keptPairs().toSet()) { progress -> current.update { it.copy(scan = progress) } }
            publish { it.copy(scan = scan) }
        }
    }

    fun dismiss(pair: Comparison) {
        scope.launch {
            libraryDao.putMarker(AppMarkerEntity(pair.keepKey, "1"))
            current.update { ui -> ui.copy(scan = ui.scan?.let { it.copy(results = it.results - pair) }) }
        }
    }

    fun reconsider() = work("Clearing previous comparisons") {
        libraryDao.resetKeptPairs()
        publish { it.copy(message = "Next scan will include pairs you previously kept.") }
    }

    fun clearCache() = work("Clearing audio analysis") {
        EvidenceDatabase.get(context).evidence().clear()
        publish { it.copy(scan = null, message = "Analysis cleared. Your edits are safe.") }
    }

    private suspend fun found(matches: List<MusicRecording>) {
        publish { it.copy(results = matches, enriching = false, selected = null, editions = emptyList(), positions = emptyList(), preview = null,
            message = if (matches.isEmpty()) "No recording found. Try the title without the artist." else "") }
    }

    private fun lookup(label: String, block: suspend () -> Unit) {
        if (current.value.busy.isNotEmpty()) return
        enrichment?.cancel()
        current.update { it.copy(enriching = false) }
        work(label, block)
    }

    fun search(title: String, artist: String) = lookup("Searching MusicBrainz") { found(mb.search(title, artist)) }

    fun byIds(song: SongRef) = lookup("Checking recording IDs") {
        val local = song.identity(current.value.tags)
        found(mb.lookup(local.recordings, local.isrcs))
    }

    fun byAudio(song: SongRef) = lookup("Identifying audio") {
        val tags = inspector.read(song, audio = true)
        currentCoroutineContext().ensureActive()
        val audio = acoust.identify(tags)
        val initial = audio.recordings.ifEmpty { mb.lookup(audio.scores.keys.toList()) }
        val matches = LibraryMetadata.rankRecordings(initial, audio.scores, song.identity(tags)).take(6)
        found(matches)
        if (audio.recordings.isNotEmpty()) withContext(Dispatchers.Main.immediate) {
            current.update { it.copy(enriching = true) }
            enrichment = scope.launch(Dispatchers.IO) {
                for (row in matches) {
                    ensureActive()
                    val info = try { mb.recording(row.id) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { break } ?: continue
                    val enriched = info.copy(isrcs = info.isrcs.ifEmpty { row.isrcs },
                        albums = (row.albums + info.albums).distinctBy { it.id })
                    // Never reorder under a finger, or replace a choice the listener has already made.
                    publish { ui -> ui.copy(results = ui.results.map { if (it.id == row.id) enriched else it }) }
                }
                publish { it.copy(enriching = false) }
            }
        }
    }

    fun link() = work("Connecting AcoustID") {
        val code = acoust.link()
        publish { it.copy(link = code) }
        acoust.awaitApproval(code)
        publish { it.copy(linked = true, message = "Connected. You can now identify this song.") }
    }

    fun disconnect() = work("Removing link") {
        acoust.disconnect()
        publish { it.copy(linked = false) }
    }

    fun select(result: MusicRecording) {
        enrichment?.cancel()
        current.update { it.copy(selected = result, enriching = false, editions = emptyList(), positions = emptyList(), preview = null, message = "") }
    }

    fun editions(id: String, album: String) = work("Finding editions") {
        val editions = LibraryMetadata.rankEditions(mb.editions(id), album)
        publish { it.copy(editions = editions, message = if (editions.isEmpty()) "No editions listed." else "") }
    }

    fun selectEdition(edition: Edition, id: String) = work("Checking track order") {
        publish { it.copy(positions = emptyList(), preview = null) }
        val positions = mb.positions(edition, id)
        publish { it.copy(positions = positions, preview = null, message = if (positions.isEmpty()) "No track position found." else "") }
    }

    fun preview(edition: Edition) = work("Downloading cover") {
        val picture = mb.cover(edition.id)
        publish { it.copy(preview = picture) }
    }

    private fun change(song: SongRef, stamp: String, title: String, artist: String, album: String, track: Int,
                       disc: Int, recording: MusicRecording?, cover: String?): SongRef {
        check(stamp == context.fileVersion(song.uri)?.stamp) { "The file changed. Reopen its details." }
        val original = song.original()
        val edit = SongEdit(stamp, original.title, original.artist, original.album, original.trackNumber,
            original.discNumber, recording?.id ?: song.edit?.recording, cover,
            recording?.isrcs ?: song.edit?.isrcs.orEmpty())
        return song.copy(title = title.trim(), artist = artist.trim().ifBlank { "Unknown artist" },
            album = album.trim().ifBlank { "Unknown album" }, trackNumber = track, discNumber = disc, edit = edit)
    }

    private suspend fun commit(changes: Map<String, SongRef>) = withContext(Dispatchers.Main.immediate) {
        check(!library.value.isScanning) { "Wait for the library scan to finish." }
        applyEdits(changes)
        current.update { ui -> ui.copy(missingArt = ui.missingArt?.minus(changes.filterValues { it.edit?.cover != null }.keys)) }
        back("Saved in SwipeTune")
    }

    fun save(song: SongRef, title: String, artist: String, album: String, track: Int, disc: Int, edition: Edition?, useCover: Boolean) {
        val ui = current.value
        val stamp = ui.tags?.stamp ?: return
        work("Saving") {
            val cover = ui.preview?.takeIf { useCover }?.let { image ->
                val id = requireNotNull(mbid(edition?.id))
                val file = AtomicFile(context.filesDir.resolve("cover-$id.jpg"))
                val output = file.startWrite()
                try {
                    check(image.compress(Bitmap.CompressFormat.JPEG, 94, output))
                    file.finishWrite(output)
                } catch (error: Exception) { file.failWrite(output); throw error }
                id
            } ?: song.edit?.cover
            val changed = change(song, stamp, title, artist, album, track, disc, ui.selected, cover)
            commit(mapOf(song.uri to changed))
        }
    }

    fun restore(song: SongRef) = work("Restoring") {
        check(context.fileVersion(song.uri)?.stamp == song.edit?.stamp) { "The file changed. Rescan your music." }
        commit(mapOf(song.uri to song.original()))
    }

    fun suggest(songs: List<SongRef>) {
        current.update { it.copy(page = ImprovePage.BATCH, batch = emptyList()) }
        work("Checking songs") {
            val matches = mutableListOf<Suggestion>()
            for ((index, song) in songs.withIndex()) {
                publish { it.copy(busy = "Checking song ${index + 1} of ${songs.size}") }
                val tags = try { inspector.read(song) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { continue }
                val identity = song.identity(tags)
                val candidates = if (identity.isrcs.isNotEmpty() || identity.recordings.isNotEmpty())
                    mb.lookup(identity.recordings, identity.isrcs) else mb.search(song.title, song.artist)
                // Never guess an album or resolve multiple recordings in bulk.
                val result = candidates.singleOrNull() ?: continue
                if (result.artist.isBlank() || result.title == song.title && result.artist == song.artist) continue
                if (result.duration > 0 && song.durationMs > 0 && kotlin.math.abs(result.duration - song.durationMs) > 3500) continue
                matches += Suggestion(song, tags.stamp, result)
                publish { it.copy(batch = matches.toList()) }
            }
            publish { it.copy(message = "Only unambiguous changes are shown. Check other songs individually.") }
        }
    }

    fun saveBatch(selected: Set<String>) = work("Saving changes") {
        val changes = current.value.batch.filter { it.song.uri in selected }.associate { (s, stamp, r) ->
            s.uri to change(s, stamp, r.title, r.artist, s.album, s.trackNumber, s.discNumber, r, s.edit?.cover)
        }
        commit(changes)
    }
}
