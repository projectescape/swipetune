package dev.swipetune.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shows a new [PersistedState] in the UI state immediately and writes it to Room in the background.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class PersistenceWriter(
    private val store: SessionStore,
    private val state: MutableStateFlow<AppUiState>,
) {
    // Saves are written by one coroutine, newest snapshot wins. [persisted] is what Room holds,
    // so a failed write is retried as part of the next one instead of being lost.
    private val saveSignal = Channel<Unit>(Channel.CONFLATED)
    private val saveLock = Mutex()
    @Volatile private var persisted = PersistedState()
    @Volatile private var pendingSave: PersistedState? = null
    // The library couldn't be read. Writing a partial view could overwrite the real data.
    @Volatile var savesDisabled = false
        private set

    /** Called once the saved library has been loaded (or failed to load). */
    fun onLoaded(loaded: PersistedState, loadFailed: Boolean) {
        savesDisabled = loadFailed
        // Anything "saved" before loading was based on an empty library.
        pendingSave = null
        persisted = loaded
    }

    /** Runs for the lifetime of the caller's scope, writing each signalled snapshot. */
    suspend fun processSaves() {
        for (signal in saveSignal) flushSaves()
    }

    /**
     * Writes the newest snapshot to Room as a targeted diff (a swipe is a few rows, not the library).
     * Returns false when it couldn't; failures are shown, never thrown.
     */
    suspend fun flushSaves(): Boolean = withContext(Dispatchers.IO) {
        saveLock.withLock { writePendingLocked() }
    }

    /**
     * Writes pending changes, then runs [commit] with what Room now holds, under the save lock: no
     * newer snapshot (one that removed a song) can be saved in between. Skipped if the save failed.
     */
    suspend fun withStored(commit: suspend (PersistedState) -> Unit) = withContext(Dispatchers.IO) {
        saveLock.withLock { if (writePendingLocked()) commit(persisted) }
    }

    /** What Room holds. After a successful [flushSaves], the newest snapshot. */
    val stored: PersistedState get() = persisted

    /**
     * Replaces the stored state through [replace], which writes it with the `save` it is given,
     * inside its own transaction (a backup restore, together with its play history). Pending
     * changes are written first; if they can't be, nothing is replaced.
     */
    suspend fun replaceStored(replace: suspend (save: suspend (PersistedState) -> Unit) -> PersistedState): PersistedState =
        withContext(Dispatchers.IO) {
            saveLock.withLock {
                check(writePendingLocked()) { "Couldn’t save your latest changes, so the backup wasn’t restored." }
                val before = persisted
                replace { after -> store.write(before, after) }.also { persisted = it }
            }
        }

    /** The body of [flushSaves], for callers already holding [saveLock]. */
    private suspend fun writePendingLocked(): Boolean {
        val target = pendingSave ?: return !savesDisabled
        if (savesDisabled) return false
        if (target === persisted) return true
        return try {
            store.write(persisted, target)
            persisted = target
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A failed write must never take the whole app down or stop later saves.
            reportSaveFailure("Couldn’t save your changes", error)
            false
        }
    }

    private suspend fun reportSaveFailure(message: String, error: Exception) {
        android.util.Log.e("SwipeTune", message, error)
        withContext(Dispatchers.Main) {
            state.update { it.copy(errorMessage = "$message. ${error.message ?: "Try again."}") }
        }
    }

    fun saveAndShow(persisted: PersistedState) {
        val playback = state.value
        state.value = persisted.toUiState().copy(
            nowPlayingUri = playback.nowPlayingUri,
            metadata = playback.metadata,
            isPlaying = playback.isPlaying,
            queueIndex = playback.queueIndex,
            canUndoQueue = playback.canUndoQueue,
            durationMs = playback.durationMs,
            isScanning = playback.isScanning,
            isDeleting = playback.isDeleting,
            statusMessage = playback.statusMessage,
            errorMessage = playback.errorMessage,
            recoveryNotice = playback.recoveryNotice,
            playbackQueue = playback.playbackQueue,
            shuffleEnabled = playback.shuffleEnabled,
            repeatMode = playback.repeatMode,
            playbackPreferences = playback.playbackPreferences,
            recentHistory = playback.recentHistory,
            lyrics = playback.lyrics,
            selectedSongUris = playback.selectedSongUris,
        )
        pendingSave = persisted
        saveSignal.trySend(Unit)
    }
}

internal fun PersistedState.toUiState() = AppUiState(
    folderUri = folderUri,
    songs = songs,
    decisions = decisions,
    swipeOrder = swipeOrder,
    swipeCursor = swipeCursor.coerceIn(0, swipeOrder.size),
    history = history,
    reviewFolderName = reviewFolderName,
    favorites = favorites,
    playlists = playlists,
    themeMode = themeMode,
    dynamicColor = dynamicColor,
    artworkAtmosphere = artworkAtmosphere,
    expressiveMotion = expressiveMotion,
    compactLibraryRows = compactLibraryRows,
    albumSort = albumSort,
    mediaStoreVersion = mediaStoreVersion,
    missingSongs = missingSongs,
)

internal fun AppUiState.toPersisted() = PersistedState(
    folderUri = folderUri,
    songs = songs,
    decisions = decisions,
    swipeOrder = swipeOrder,
    swipeCursor = swipeCursor,
    history = history,
    reviewFolderName = reviewFolderName,
    favorites = favorites,
    playlists = playlists,
    themeMode = themeMode,
    dynamicColor = dynamicColor,
    artworkAtmosphere = artworkAtmosphere,
    expressiveMotion = expressiveMotion,
    compactLibraryRows = compactLibraryRows,
    albumSort = albumSort,
    mediaStoreVersion = mediaStoreVersion,
    missingSongs = missingSongs,
)
