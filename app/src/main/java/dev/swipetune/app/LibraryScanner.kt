package dev.swipetune.app

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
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
                val songs = withContext(Dispatchers.IO) { repository.scanAndIndex(uri, state.value.songs) }
                mergeScannedLibrary(songs, uri.toString(), mediaStoreVersion())
            }.onSuccess { persisted ->
                writer.saveAndShow(persisted)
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
                val songs = withContext(Dispatchers.IO) {
                    state.value.folderUri?.let { repository.scanAndIndex(Uri.parse(it), state.value.songs) } ?: repository.scanDevice(state.value.songs)
                }
                repository.resetArtworkMisses()
                val current = state.value
                val version = mediaStoreVersion()
                if (songs == current.songs && version == current.mediaStoreVersion) null
                else mergeScannedLibrary(songs, current.folderUri, version)
            }.onSuccess { persisted ->
                if (persisted != null) writer.saveAndShow(persisted)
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
        if (idsTrusted(saved, mediaStoreVersion)) return reconcileLibrary(saved, songs, folderUri, mediaStoreVersion)
        // Saved URIs are being re-matched to this device's files: lyrics and edits must follow them.
        val moved = remapMapping(saved, songs).filter { (from, to) -> from != to }
        val carried = if (moved.isEmpty()) songs else withContext(Dispatchers.IO) {
            runCatching { lyricsRepository.move(moved) }
                .onFailure { android.util.Log.w("SwipeTune", "Couldn't move lyrics after remap", it) }
            carryEdits(saved.songs, songs, moved, repository::editStamp)
        }
        return reconcileLibrary(saved, carried, folderUri, mediaStoreVersion)
    }
}

private const val FOREGROUND_REFRESH_COOLDOWN_MS = 60_000L
