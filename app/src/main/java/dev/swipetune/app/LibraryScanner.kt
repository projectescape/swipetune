package dev.swipetune.app

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Scans the device or a chosen folder, merges the result into the saved library and
 * watches MediaStore for changes. One scan runs at a time ([scanLock]).
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class LibraryScanner(
    private val application: Application,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val repository: MusicRepository,
    private val lyricsRepository: LyricsRepository,
    private val writer: PersistenceWriter,
    private val database: SwipeTuneDatabase,
) {
    private var observingDeviceLibrary = false
    private var mediaStoreRescanJob: Job? = null
    private var lastForegroundRefreshMs = 0L
    private val scanLock = Mutex()
    // A MediaStore change that arrives mid-scan may not be in that scan's results; rescan after it.
    private var rescanRequested = false
    private val mediaStoreObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            mediaStoreRescanJob?.cancel()
            mediaStoreRescanJob = scope.launch {
                delay(700)
                scanDeviceLibrary(announce = false)
            }
        }
    }

    fun loadFolder(uri: Uri) {
        // Wait for any scan in progress: two scans merging into the same state would race.
        scope.launch { scanLock.withLock {
            state.update { it.copy(isScanning = true, errorMessage = null, statusMessage = "Adding folder…") }
            runCatching {
                val scan = withContext(Dispatchers.IO) { repository.scanAndIndex(uri, state.value.songs) }
                mergeScannedLibrary(scan.songs, uri.toString(), mediaStoreVersion()) to scan
            }.onSuccess { (persisted, scan) ->
                writer.saveAndShow(persisted)
                indexAfterSave(scan)
                state.update {
                    it.copy(isScanning = false, statusMessage = "Library updated · ${persisted.songs.size} songs")
                }
            }.onFailure { error ->
                state.update {
                    it.copy(isScanning = false, statusMessage = null, errorMessage = error.message ?: "Could not scan folder")
                }
            }
        }
        runRequestedRescan() }
    }

    fun scanDeviceLibrary(announce: Boolean) {
        if (state.value.isScanning || scanLock.isLocked) {
            rescanRequested = true
            return
        }
        scope.launch { scanLock.withLock {
            rescanRequested = false
            state.update {
                it.copy(
                    isScanning = true,
                    errorMessage = null,
                    statusMessage = if (announce) "Indexing device music…" else null,
                )
            }
            runCatching {
                val scan = withContext(Dispatchers.IO) {
                    state.value.folderUri?.let { repository.scanAndIndex(Uri.parse(it), state.value.songs) } ?: repository.scanDevice(state.value.songs)
                }
                repository.resetArtworkMisses()
                val current = state.value
                val version = mediaStoreVersion()
                val songs = scan.songs
                (if (songs == current.songs && version == current.mediaStoreVersion) null
                else mergeScannedLibrary(songs, current.folderUri, version)) to scan
            }.onSuccess { (persisted, scan) ->
                if (persisted != null) writer.saveAndShow(persisted)
                indexAfterSave(scan)
                state.update {
                    it.copy(
                        isScanning = false,
                        statusMessage = if (announce) "Indexed ${it.songs.size} songs" else null,
                    )
                }
            }.onFailure { error ->
                state.update {
                    it.copy(isScanning = false, statusMessage = null, errorMessage = error.message ?: "Could not index device music")
                }
            }
        }
        runRequestedRescan() }
    }

    private fun runRequestedRescan() {
        if (!rescanRequested) return
        rescanRequested = false
        scanDeviceLibrary(announce = false)
    }

    // MediaStore.getVersion is a call into another process; keep it off the main thread.
    private suspend fun mediaStoreVersion() = withContext(Dispatchers.IO) { repository.mediaStoreVersion() }

    fun onAppForeground() {
        startObservingDeviceLibrary()
        val now = System.currentTimeMillis()
        if (state.value.songs.isEmpty()) {
            lastForegroundRefreshMs = now
            scanDeviceLibrary(announce = true)
        } else if (now - lastForegroundRefreshMs >= FOREGROUND_REFRESH_COOLDOWN_MS) {
            lastForegroundRefreshMs = now
            scanDeviceLibrary(announce = false)
        }
    }

    fun startObservingDeviceLibrary() {
        if (observingDeviceLibrary) return
        val resolver = application.contentResolver
        // Audio only: watching MediaStore.Files re-indexed the library whenever any photo or download changed.
        resolver.registerContentObserver(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, mediaStoreObserver)
        observingDeviceLibrary = true
    }

    fun stopObservingDeviceLibrary() {
        if (!observingDeviceLibrary) return
        mediaStoreRescanJob?.cancel()
        application.contentResolver.unregisterContentObserver(mediaStoreObserver)
        observingDeviceLibrary = false
    }

    private suspend fun mergeScannedLibrary(songs: List<SongRef>, folderUri: String?, mediaStoreVersion: String?): PersistedState {
        val old = state.value
        if (scanLooksUnavailable(old.songs, songs)) throw LibraryUnavailable()
        val saved = old.toPersisted()
        // Not while Room is unreadable: the merged state won't be saved, so nothing may move history or lyrics.
        if (writer.savesDisabled) return reconcileLibrary(saved, songs, folderUri, mediaStoreVersion)
        if (idsTrusted(saved, mediaStoreVersion)) {
            followLyrics(null, firstMatch = false)
            return reconcileLibrary(saved, songs, folderUri, mediaStoreVersion)
        }
        // Saved URIs are being re-matched to this device's files: history, lyrics and edits follow them.
        val remap = remapMapping(saved, songs)
        // Move listening history first: if this fails the state isn't saved, so the match runs again.
        val firstMatch = moveListeningHistory(remap, mediaStoreVersion)
        // Only verified matches carry a song's own data; nothing is moved onto an unchecked file.
        val moved = remap.verified.filter { (from, to) -> from != to }
        // Lyrics files aren't transactional: move them once per MediaStore database, like the
        // history, so a retried merge can't shift them again along a chain (19 -> 20 -> 21).
        followLyrics(remap.verified, firstMatch)
        val carried = if (moved.isEmpty()) songs else withContext(Dispatchers.IO) {
            carryEdits(saved.songs + saved.missingSongs, songs, moved, repository::editStamp)
        }
        return reconcileLibrary(saved, carried, folderUri, mediaStoreVersion)
    }

    /** See [LyricsRepository.followMatches]. A failure leaves the files where they were. */
    private suspend fun followLyrics(verified: Map<String, String>?, firstMatch: Boolean) = withContext(Dispatchers.IO) {
        runCatching { lyricsRepository.followMatches(verified, firstMatch) }
            .onFailure { android.util.Log.w("SwipeTune", "Couldn't move lyrics after remap", it) }
    }

    /**
     * Applies the verified song matches to `play_events` once per MediaStore database, in one
     * transaction. Returns false when this database was already matched.
     */
    private suspend fun moveListeningHistory(remap: UriRemap, mediaStoreVersion: String?): Boolean {
        val dao = database.libraryDao()
        return database.withTransaction {
            // Already matched to this database: the state save after a previous match didn't complete.
            if (mediaStoreVersion != null && dao.marker(PLAY_EVENTS_MEDIA_STORE_MARKER)?.value == mediaStoreVersion) return@withTransaction false
            val events = dao.playEventsOnce()
            val moved = remapPlayEvents(events, remap)
            if (moved != events) {
                // Rewriting the table at once handles chains such as 19 -> 20 and 20 -> 21.
                dao.clearPlayEvents()
                if (moved.isNotEmpty()) dao.addPlayEvents(moved)
            }
            mediaStoreVersion?.let { dao.putMarker(AppMarkerEntity(PLAY_EVENTS_MEDIA_STORE_MARKER, it)) }
            true
        }
    }

    /**
     * Writes a scan's file details only once the merged library state is in Room: until then the
     * tracks table holds the details the next merge checks files against (see [PendingIndex]).
     */
    private suspend fun indexAfterSave(scan: MusicRepository.LibraryScan) {
        try {
            writer.withStored { stored -> scan.index.commit(stored.songs.associateBy(SongRef::uri)) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Only browsing details (Android Auto, folders) are stale; the next scan writes them again.
            android.util.Log.e("SwipeTune", "Couldn't index the library", error)
        }
    }
}

private const val FOREGROUND_REFRESH_COOLDOWN_MS = 60_000L
