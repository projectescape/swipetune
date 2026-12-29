package dev.swipetune.app

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The facade the UI talks to. It owns the single [AppUiState] flow and hands it to the
 * collaborators that do the work: [PlaybackController], [LibraryScanner], [ReviewActions],
 * [PlaylistActions], [DeletionFlow], [BackupActions] and [PersistenceWriter].
 */
class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SessionStore(application)
    private val repository = MusicRepository(application)
    private val database = SwipeTuneDatabase.get(application)
    private val playbackPreferencesStore = PlaybackPreferencesStore(application)
    private val backupManager = AppBackupManager(application)
    private val lyricsRepository = LyricsRepository(application)
    private val m3uManager = M3uPlaylistManager(application)
    private val _state = MutableStateFlow(AppUiState(isScanning = true))
    private val foreground = MutableStateFlow(false)
    private val restored: Job
    val state: StateFlow<AppUiState> = _state.asStateFlow()
    private val controllerFuture: ListenableFuture<MediaController>
    private val artworkDispatcher = Dispatchers.IO.limitedParallelism(3)

    private val writer = PersistenceWriter(store, _state)
    private val playback = PlaybackController(viewModelScope, _state, repository, lyricsRepository)
    private val scanner = LibraryScanner(application, viewModelScope, _state, repository, lyricsRepository, writer, database)
    private val review = ReviewActions(_state, writer, playback)
    private val playlists = PlaylistActions(viewModelScope, _state, writer, m3uManager)
    private val deletion = DeletionFlow(application, viewModelScope, _state, repository, writer, playback, scanner)
    private val backups = BackupActions(viewModelScope, _state, writer, scanner, backupManager, playbackPreferencesStore, lyricsRepository)

    val positionMs = playback.positionMs
    val deleteRequests = deletion.deleteRequests

    init {
        restored = viewModelScope.launch {
            val (loaded, failure) = withContext(Dispatchers.IO) {
                try {
                    store.load() to null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    android.util.Log.e("SwipeTune", "Couldn't load the library", error)
                    // Show the pre-upgrade copy if there is one, but never write over Room.
                    (store.legacySnapshot() ?: PersistedState()) to error
                }
            }
            writer.onLoaded(loaded, loadFailed = failure != null)
            _state.value = loaded.toUiState().copy(
                playbackPreferences = withContext(Dispatchers.IO) { playbackPreferencesStore.load() },
                errorMessage = if (failure != null) {
                    "Couldn’t open your saved library, so changes won’t be saved until SwipeTune restarts. Nothing was deleted."
                } else null,
                recoveryNotice = store.recoveryNotice,
            )
            startSessionObservers()
        }
        val token = SessionToken(application, ComponentName(application, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(application, token).buildAsync()
        controllerFuture.addListener(
            {
                viewModelScope.launch {
                    restored.join()
                    runCatching { controllerFuture.get() }
                        .onSuccess(playback::attachPlayer)
                        .onFailure { error ->
                            _state.update {
                                it.copy(errorMessage = error.message ?: "Could not connect to the music player")
                            }
                        }
                }
            },
            ContextCompat.getMainExecutor(application),
        )
        viewModelScope.launch {
            combine(foreground, state) { visible, ui -> visible && ui.isPlaying }
                .distinctUntilChanged().collectLatest { active ->
                    playback.updatePlaybackPosition()
                    while (active && isActive) {
                        delay(400)
                        playback.updatePlaybackPosition()
                    }
                }
        }
    }

    private fun startSessionObservers() {
        viewModelScope.launch {
            writer.processSaves()
        }
        // Room couldn't open: touching it again (even to observe) fails the same way, on the main thread.
        if (writer.savesDisabled) return
        viewModelScope.launch {
            database.libraryDao().observeRecent()
                .catch { error -> android.util.Log.e("SwipeTune", "Couldn't read listening history", error) }
                .collect { history -> _state.update { it.copy(recentHistory = history) } }
        }
    }

    suspend fun awaitLibrary() = restored.join()

    fun setVisible(visible: Boolean) {
        foreground.value = visible
    }

    // Library scanning
    fun loadFolder(uri: Uri) = scanner.loadFolder(uri)
    fun scanDeviceLibrary(announce: Boolean = true) = scanner.scanDeviceLibrary(announce)
    fun onAppForeground() = scanner.onAppForeground()
    fun startObservingDeviceLibrary() = scanner.startObservingDeviceLibrary()
    fun stopObservingDeviceLibrary() = scanner.stopObservingDeviceLibrary()

    fun rescanLibrary() {
        scanDeviceLibrary()
    }

    fun onAudioPermissionDenied() {
        _state.update {
            it.copy(errorMessage = "Music access is off. Grant audio permission in Android settings, or add a folder from SwipeTune settings.")
        }
    }

    // Review
    fun prepareReview(folderName: String?) = review.prepareReview(folderName)
    fun clearReviewDecision(song: SongRef) = review.clearReviewDecision(song)
    fun setReviewDecision(song: SongRef, decision: ReviewDecision?) = review.setReviewDecision(song, decision)
    fun decide(decision: ReviewDecision) = review.decide(decision)
    fun undo() = review.undo()
    fun restore(song: SongRef) = review.restore(song)
    fun restartReview() = review.restartReview()

    // Playback
    fun play(song: SongRef, autoplay: Boolean = true) = playback.play(song, autoplay)
    fun playReviewSong(song: SongRef) = playback.playReviewSong(song)
    fun playCollection(songs: List<SongRef>, start: SongRef? = null) = playback.playCollection(songs, start)
    fun playCurrentSwipe() = playback.playCurrentSwipe()
    fun togglePlayPause() = playback.togglePlayPause()
    fun enterReviewMode() = playback.enterReviewMode()
    fun exitReviewMode() = playback.exitReviewMode()
    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playback.seekBy(deltaMs)
    fun nextVisibleSong() = playback.nextVisibleSong()
    fun previousVisibleSong() = playback.previousVisibleSong()
    fun skipToPreviousTrack() = playback.skipToPreviousTrack()
    fun shuffleLibrary() = playback.shuffleLibrary()
    fun toggleShuffle() = playback.toggleShuffle()
    fun cycleRepeatMode() = playback.cycleRepeatMode()

    // Queue
    fun playQueueItem(index: Int) = playback.playQueueItem(index)
    fun removeQueueItem(index: Int) = playback.removeQueueItem(index)
    fun playNext(songs: List<SongRef>) = playback.playNext(songs)
    fun appendToQueue(songs: List<SongRef>) = playback.appendToQueue(songs)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playback.moveQueueItem(fromIndex, toIndex)
    fun clearUpcomingQueue() = playback.clearUpcomingQueue()
    fun undoQueueEdit() = playback.undoQueueEdit()
    fun saveQueueAsPlaylist(name: String) = playlists.saveQueueAsPlaylist(name)

    // Selection
    fun toggleSongSelection(song: SongRef) = _state.update { current ->
        current.copy(
            selectedSongUris = if (song.uri in current.selectedSongUris) {
                current.selectedSongUris - song.uri
            } else {
                current.selectedSongUris + song.uri
            },
        )
    }

    fun clearSongSelection() = _state.update { it.copy(selectedSongUris = emptySet()) }

    fun playSelectedNext() {
        playNext(_state.value.selectedSongs())
        clearSongSelection()
    }

    fun appendSelected() {
        appendToQueue(_state.value.selectedSongs())
        clearSongSelection()
    }

    fun favoriteSelected() {
        val selected = _state.value.selectedSongUris
        if (selected.isEmpty()) return
        playlists.addFavorites(selected)
        clearSongSelection()
    }

    fun rejectSelected() {
        val selected = _state.value.selectedSongUris
        if (selected.isEmpty()) return
        review.reject(selected)
        clearSongSelection()
    }

    internal val improvements = LibraryImprovements(getApplication(), viewModelScope, state, ::applyLibraryEdits)

    private fun applyLibraryEdits(changes: Map<String, SongRef>) {
        val old = _state.value
        val songs = old.songs.map { changes[it.uri] ?: it }
        writer.saveAndShow(old.toPersisted().copy(songs = songs))
        changes[old.nowPlayingUri]?.let { playback.showCurrentSong(it) }
        playback.replaceEditedItems(changes)
        _state.update { it.copy(statusMessage = "Saved in SwipeTune") }
    }

    // Favorites and playlists
    fun toggleFavorite(song: SongRef) = playlists.toggleFavorite(song)
    fun createPlaylist(name: String): String? = playlists.createPlaylist(name)
    fun deletePlaylist(id: String) = playlists.deletePlaylist(id)
    fun addToPlaylists(ids: Set<String>, uris: List<String>, newName: String = "") = playlists.addToPlaylists(ids, uris, newName)
    fun removeFromPlaylist(playlistId: String, song: SongRef) = playlists.removeFromPlaylist(playlistId, song)
    fun movePlaylistSong(playlistId: String, fromIndex: Int, toIndex: Int) = playlists.movePlaylistSong(playlistId, fromIndex, toIndex)
    fun duplicatePlaylist(playlistId: String) = playlists.duplicatePlaylist(playlistId)
    fun quickFillPlaylist(playlistId: String) = playlists.quickFillPlaylist(playlistId)
    fun setPlaylistCover(playlistId: String, uri: Uri) = playlists.setPlaylistCover(playlistId, uri)
    fun exportPlaylist(playlistId: String, destination: Uri) = playlists.exportPlaylist(playlistId, destination)
    fun importPlaylist(source: Uri) = playlists.importPlaylist(source)

    // Artwork
    fun cachedArtwork(song: SongRef) = repository.cachedArt(song)

    suspend fun loadArtwork(song: SongRef, large: Boolean) = withContext(artworkDispatcher) {
        runCatching { repository.artwork(song, thumbnail = !large) }.getOrNull()
    }

    // Appearance and playback settings
    fun setThemeMode(mode: ThemeMode) {
        writer.saveAndShow(_state.value.toPersisted().copy(themeMode = mode))
    }

    fun setDynamicColor(enabled: Boolean) {
        writer.saveAndShow(_state.value.toPersisted().copy(dynamicColor = enabled))
    }

    fun setArtworkAtmosphere(enabled: Boolean) = writer.saveAndShow(_state.value.toPersisted().copy(artworkAtmosphere = enabled))
    fun setExpressiveMotion(enabled: Boolean) = writer.saveAndShow(_state.value.toPersisted().copy(expressiveMotion = enabled))
    fun setAlbumSort(sort: AlbumSort) {
        if (_state.value.albumSort != sort) writer.saveAndShow(_state.value.toPersisted().copy(albumSort = sort))
    }

    fun setCompactLibraryRows(enabled: Boolean) = writer.saveAndShow(_state.value.toPersisted().copy(compactLibraryRows = enabled))

    fun updatePlaybackPreferences(transform: (PlaybackPreferences) -> PlaybackPreferences) {
        val updated = transform(_state.value.playbackPreferences)
        playbackPreferencesStore.save(updated)
        _state.update { it.copy(playbackPreferences = updated) }
        getApplication<Application>().startService(
            android.content.Intent(getApplication(), PlaybackService::class.java).setAction(PlaybackService.ACTION_REFRESH_FEATURES),
        )
    }

    fun setSleepTimer(minutes: Int) {
        updatePlaybackPreferences {
            it.copy(sleepDeadlineMs = if (minutes <= 0) 0 else System.currentTimeMillis() + minutes * 60_000L)
        }
    }

    // Backup and lyrics
    fun exportBackup(uri: Uri) = backups.exportBackup(uri)
    fun importBackup(uri: Uri) = backups.importBackup(uri)
    fun importLyrics(uri: Uri) = backups.importLyrics(uri)

    // Deletion
    fun requestDeleteRejected() = deletion.requestDeleteSongs(_state.value.rejectedSongs)
    fun requestDeleteSong(song: SongRef) = deletion.requestDeleteSongs(listOf(song))
    fun completeDeleteRequest(approved: Boolean) = deletion.completeDeleteRequest(approved)

    fun clearMessage() = _state.update { it.copy(statusMessage = null, errorMessage = null) }

    fun dismissRecoveryNotice() = _state.update { it.copy(recoveryNotice = null) }

    override fun onCleared() {
        playback.cancelQueueBuild()
        scanner.stopObservingDeviceLibrary()
        playback.detachPlayer()
        MediaController.releaseFuture(controllerFuture)
        playback.clearPlayer()
    }
}

private fun AppUiState.selectedSongs(): List<SongRef> = visibleSongs.filter { it.uri in selectedSongUris }
