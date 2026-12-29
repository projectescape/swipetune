package dev.swipetune.app

import android.app.Application
import android.content.ComponentName
import android.content.IntentSender
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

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
    private var player: MediaController? = null
    private val _positionMs = MutableStateFlow(0L)
    val positionMs = _positionMs.asStateFlow()
    private var metadataJob: Job? = null
    private var queueOffset = 0
    private var queueBuildJob: Job? = null
    private var queueBuildGeneration = 0
    private var isBuildingQueue = false
    private var queueUndo: QueueSnapshot? = null
    private val artworkDispatcher = Dispatchers.IO.limitedParallelism(3)
    private var reviewModeActive = false
    private var normalPlayback: NormalPlaybackSnapshot? = null
    private var observingDeviceLibrary = false
    private var mediaStoreRescanJob: Job? = null
    private var lastForegroundRefreshMs = 0L
    private val scanLock = Mutex()
    // Saves are written by one coroutine, newest snapshot wins. [persisted] is what Room holds,
    // so a failed write is retried as part of the next one instead of being lost.
    private val saveSignal = Channel<Unit>(Channel.CONFLATED)
    private val saveLock = Mutex()
    @Volatile private var persisted = PersistedState()
    @Volatile private var pendingSave: PersistedState? = null
    // The library couldn't be read. Writing a partial view could overwrite the real data.
    @Volatile private var savesDisabled = false
    private val _deleteRequests = Channel<IntentSender>(Channel.BUFFERED)
    val deleteRequests = _deleteRequests.receiveAsFlow()
    private var pendingDeletion: PendingDeletion? = null
    private val mediaStoreObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            mediaStoreRescanJob?.cancel()
            mediaStoreRescanJob = viewModelScope.launch {
                delay(700)
                scanDeviceLibrary(announce = false)
            }
        }
    }

    private val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updatePlaybackPosition()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
            ) {
                updatePlaybackPosition()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val uri = mediaItem?.mediaId?.takeIf(String::isNotBlank) ?: return
                val song = _state.value.song(uri) ?: return
                showCurrentSong(song)
                val index = player?.currentMediaItemIndex ?: return
                _state.update { it.copy(queueIndex = index + queueOffset) }
                updatePlaybackPosition()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _state.update { it.copy(repeatMode = repeatMode.toAppRepeatMode()) }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = "Could not play this file. It may have moved or become unavailable.",
                    )
                }
            }
        }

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
            savesDisabled = failure != null
            // Anything "saved" before loading was based on an empty library.
            pendingSave = null
            persisted = loaded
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
                        .onSuccess(::attachPlayer)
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
                    updatePlaybackPosition()
                    while (active && isActive) {
                        delay(400)
                        updatePlaybackPosition()
                    }
                }
        }
    }

    private fun startSessionObservers() {
        viewModelScope.launch {
            for (signal in saveSignal) flushSaves()
        }
        // Room couldn't open: touching it again (even to observe) fails the same way, on the main thread.
        if (savesDisabled) return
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

    fun loadFolder(uri: Uri) {
        // Wait for any scan in progress: two scans merging into the same state would race.
        viewModelScope.launch { scanLock.withLock {
            _state.update { it.copy(isScanning = true, errorMessage = null, statusMessage = "Adding folder…") }
            runCatching {
                val scan = withContext(Dispatchers.IO) { repository.scanAndIndex(uri, _state.value.songs) }
                mergeScannedLibrary(scan.songs, uri.toString(), repository.mediaStoreVersion()) to scan
            }.onSuccess { (persisted, scan) ->
                saveAndShow(persisted)
                indexAfterSave(scan)
                _state.update {
                    it.copy(isScanning = false, statusMessage = "Library updated · ${persisted.songs.size} songs")
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(isScanning = false, statusMessage = null, errorMessage = error.message ?: "Could not scan folder")
                }
            }
        } }
    }

    fun scanDeviceLibrary(announce: Boolean = true) {
        if (_state.value.isScanning || scanLock.isLocked) return
        viewModelScope.launch { scanLock.withLock {
            _state.update {
                it.copy(
                    isScanning = true,
                    errorMessage = null,
                    statusMessage = if (announce) "Indexing device music…" else null,
                )
            }
            runCatching {
                val scan = withContext(Dispatchers.IO) {
                    _state.value.folderUri?.let { repository.scanAndIndex(Uri.parse(it), _state.value.songs) } ?: repository.scanDevice(_state.value.songs)
                }
                repository.resetArtworkMisses()
                val current = _state.value
                val version = repository.mediaStoreVersion()
                val songs = scan.songs
                (if (songs == current.songs && version == current.mediaStoreVersion) null
                else mergeScannedLibrary(songs, current.folderUri, version)) to scan
            }.onSuccess { (persisted, scan) ->
                if (persisted != null) saveAndShow(persisted)
                indexAfterSave(scan)
                _state.update {
                    it.copy(
                        isScanning = false,
                        statusMessage = if (announce) "Indexed ${it.songs.size} songs" else null,
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(isScanning = false, statusMessage = null, errorMessage = error.message ?: "Could not index device music")
                }
            }
        } }
    }

    fun onAppForeground() {
        startObservingDeviceLibrary()
        val now = System.currentTimeMillis()
        if (_state.value.songs.isEmpty()) {
            lastForegroundRefreshMs = now
            scanDeviceLibrary(announce = true)
        } else if (now - lastForegroundRefreshMs >= FOREGROUND_REFRESH_COOLDOWN_MS) {
            lastForegroundRefreshMs = now
            scanDeviceLibrary(announce = false)
        }
    }

    fun startObservingDeviceLibrary() {
        if (observingDeviceLibrary) return
        val resolver = getApplication<Application>().contentResolver
        // Audio only: watching MediaStore.Files re-indexed the library whenever any photo or download changed.
        resolver.registerContentObserver(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, mediaStoreObserver)
        observingDeviceLibrary = true
    }

    fun stopObservingDeviceLibrary() {
        if (!observingDeviceLibrary) return
        mediaStoreRescanJob?.cancel()
        getApplication<Application>().contentResolver.unregisterContentObserver(mediaStoreObserver)
        observingDeviceLibrary = false
    }

    fun onAudioPermissionDenied() {
        _state.update {
            it.copy(errorMessage = "Music access is off. Grant audio permission in Android settings, or add a folder from SwipeTune settings.")
        }
    }

    fun prepareReview(folderName: String?) {
        val current = _state.value.toPersisted()
        val candidates = current.songs.filter { it.inReviewScope(folderName) }
        val sameScope = current.reviewFolderName == folderName
        if (sameScope) {
            val valid = candidates.mapTo(hashSetOf(), SongRef::uri)
            val reviewed = current.swipeOrder.take(current.swipeCursor).filter { it in valid && it in current.decisions }
            val pending = current.swipeOrder.drop(current.swipeCursor).filter { it in valid && it !in current.decisions }.distinct()
            val additions = ReviewQueue.create(candidates, current.decisions).filterNot(pending.toSet()::contains)
            saveAndShow(current.copy(swipeOrder = reviewed + pending + additions, swipeCursor = reviewed.size))
        } else {
            saveAndShow(
                current.copy(
                    reviewFolderName = folderName,
                    swipeOrder = ReviewQueue.create(candidates, current.decisions),
                    swipeCursor = 0,
                    history = emptyList(),
                ),
            )
        }
    }

    fun clearReviewDecision(song: SongRef) {
        val current = _state.value.toPersisted()
        val nextDecisions = current.decisions - song.uri
        val belongsToScope = song.inReviewScope(current.reviewFolderName)
        val reviewed = current.swipeOrder.take(current.swipeCursor).filterNot { it == song.uri }
        val pending = current.swipeOrder.drop(current.swipeCursor).filterNot { it == song.uri }
        saveAndShow(
            current.copy(
                decisions = nextDecisions,
                swipeOrder = reviewed + pending + if (belongsToScope) listOf(song.uri) else emptyList(),
                swipeCursor = reviewed.size,
                history = current.history.filterNot { it.uri == song.uri },
            ),
        )
    }

    fun setReviewDecision(song: SongRef, decision: ReviewDecision?) {
        if (decision == null) {
            clearReviewDecision(song)
            _state.update { it.copy(statusMessage = "Review decision cleared") }
            return
        }
        val current = _state.value.toPersisted()
        val reviewed = current.swipeOrder.take(current.swipeCursor).filterNot { it == song.uri }
        val pending = current.swipeOrder.drop(current.swipeCursor).filterNot { it == song.uri }
        saveAndShow(
            current.copy(
                decisions = current.decisions + (song.uri to decision),
                swipeOrder = reviewed + pending,
                swipeCursor = reviewed.size,
                history = current.history.filterNot { it.uri == song.uri },
            ),
        )
        _state.update {
            it.copy(statusMessage = if (decision == ReviewDecision.KEPT) "Marked accepted" else "Marked rejected")
        }
    }

    fun play(song: SongRef, autoplay: Boolean = true) {
        playQueue(_state.value.visibleSongs, song, autoplay)
    }

    fun playReviewSong(song: SongRef) = playQueue(listOf(song), song, autoplay = true)

    fun playCollection(songs: List<SongRef>, start: SongRef? = null) {
        val first = start ?: songs.firstOrNull() ?: return
        playQueue(songs, first, autoplay = true)
    }

    fun playCurrentSwipe() {
        _state.value.currentSwipeSong?.let(::playReviewSong)
    }

    fun togglePlayPause() {
        player?.let {
            if (it.isPlaying) {
                it.pause()
            } else {
                if (it.playbackState == Player.STATE_IDLE) it.prepare()
                if (it.playbackState == Player.STATE_ENDED) it.seekTo(0)
                it.play()
            }
        }
    }

    fun enterReviewMode() {
        if (reviewModeActive && normalPlayback != null) return
        reviewModeActive = true
        val player = player ?: return
        val snapshot = _state.value
        normalPlayback = NormalPlaybackSnapshot(
            items = if (isBuildingQueue) snapshot.playbackQueue.mapNotNull(snapshot::song).map(::mediaItem)
                else List(player.mediaItemCount, player::getMediaItemAt),
            index = snapshot.queueIndex.coerceAtLeast(0),
            positionMs = player.currentPosition.coerceAtLeast(0),
            playWhenReady = player.playWhenReady,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
        )
    }

    fun exitReviewMode() {
        if (!reviewModeActive) return
        reviewModeActive = false
        cancelQueueBuild()
        val player = player ?: return
        val snapshot = normalPlayback
        normalPlayback = null
        val visibleUris = _state.value.visibleSongs.mapTo(hashSetOf(), SongRef::uri)
        val restoredItems = snapshot?.items.orEmpty().filter { it.mediaId in visibleUris }
        if (snapshot == null || restoredItems.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            clearNowPlaying()
            return
        }
        val previousUri = snapshot.items.getOrNull(snapshot.index)?.mediaId
        val restoredIndex = snapshot.items.take(snapshot.index).count { it.mediaId in visibleUris }.coerceAtMost(restoredItems.lastIndex)
        val restoredPosition = snapshot.positionMs.takeIf { restoredItems[restoredIndex].mediaId == previousUri } ?: 0L
        player.setMediaItems(restoredItems, restoredIndex, restoredPosition)
        player.shuffleModeEnabled = snapshot.shuffle
        player.repeatMode = snapshot.repeatMode
        player.prepare()
        player.playWhenReady = snapshot.playWhenReady
        syncQueueFromPlayer()
        restoredItems.getOrNull(restoredIndex)?.mediaId?.let { uri ->
            _state.value.song(uri)?.let(::showCurrentSong)
        }
    }

    fun seekTo(positionMs: Long) {
        val player = player ?: return
        player.seekTo(positionMs.coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
        updatePlaybackPosition()
    }

    fun seekBy(deltaMs: Long) {
        val player = player ?: return
        seekTo(player.currentPosition + deltaMs)
    }

    fun nextVisibleSong() {
        val player = player?.takeIf(Player::hasNextMediaItem) ?: return
        showSongPreview(player.nextMediaItemIndex)
        player.seekToNextMediaItem()
    }

    fun previousVisibleSong() {
        val player = player ?: return
        if (player.currentPosition > 3_000) player.seekTo(0) else skipToPreviousTrack()
    }

    // The artwork gesture explicitly asks for the adjacent track, even partway through a song.
    fun skipToPreviousTrack() {
        val player = player ?: return
        if (player.hasPreviousMediaItem()) {
            showSongPreview(player.previousMediaItemIndex)
            player.seekToPreviousMediaItem()
        }
    }

    fun shuffleLibrary() {
        val songs = _state.value.visibleSongs.shuffled()
        songs.firstOrNull()?.let { playQueue(songs, it, autoplay = true) }
    }

    fun toggleShuffle() {
        player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeatMode() {
        val player = player ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // A large library streams into Media3 in chunks. Never edit a partial timeline.
    private fun afterQueueReady(edit: () -> Unit): Boolean {
        if (!isBuildingQueue) return false
        val job = queueBuildJob ?: return false
        val generation = queueBuildGeneration
        viewModelScope.launch {
            job.join()
            if (generation == queueBuildGeneration) edit()
        }
        return true
    }

    fun playQueueItem(index: Int) {
        if (afterQueueReady { playQueueItem(index) }) return
        val player = player ?: return
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        player.play()
    }

    fun removeQueueItem(index: Int) {
        if (afterQueueReady { removeQueueItem(index) }) return
        val player = player ?: return
        if (index !in 0 until player.mediaItemCount || player.mediaItemCount == 1) return
        rememberQueueForUndo(player)
        player.removeMediaItem(index)
        syncQueueFromPlayer()
    }

    fun playNext(songs: List<SongRef>) {
        if (afterQueueReady { playNext(songs) }) return
        val player = player ?: return
        if (songs.isEmpty()) return
        if (player.mediaItemCount == 0) {
            playQueue(songs, songs.first(), autoplay = false)
            return
        }
        rememberQueueForUndo(player)
        val insertAt = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
        player.addMediaItems(insertAt, songs.map(::mediaItem))
        syncQueueFromPlayer()
        _state.update { it.copy(statusMessage = "Playing next · ${songCount(songs.size)}") }
    }

    fun appendToQueue(songs: List<SongRef>) {
        if (afterQueueReady { appendToQueue(songs) }) return
        val player = player ?: return
        if (songs.isEmpty()) return
        if (player.mediaItemCount == 0) {
            playQueue(songs, songs.first(), autoplay = false)
            return
        }
        rememberQueueForUndo(player)
        player.addMediaItems(songs.map(::mediaItem))
        syncQueueFromPlayer()
        _state.update { it.copy(statusMessage = "Added ${songCount(songs.size)} to queue") }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (afterQueueReady { moveQueueItem(fromIndex, toIndex) }) return
        val player = player ?: return
        if (fromIndex !in 0 until player.mediaItemCount || toIndex !in 0 until player.mediaItemCount || fromIndex == toIndex) return
        rememberQueueForUndo(player)
        player.moveMediaItem(fromIndex, toIndex)
        syncQueueFromPlayer()
    }

    fun clearUpcomingQueue() {
        if (afterQueueReady { clearUpcomingQueue() }) return
        val player = player ?: return
        val current = player.currentMediaItemIndex
        if (current < 0 || current + 1 >= player.mediaItemCount) return
        rememberQueueForUndo(player)
        if (current + 1 < player.mediaItemCount) player.removeMediaItems(current + 1, player.mediaItemCount)
        syncQueueFromPlayer()
    }

    fun undoQueueEdit() {
        if (afterQueueReady { undoQueueEdit() }) return
        val player = player ?: return
        val snapshot = queueUndo ?: return
        queueUndo = null
        val sameTrack = player.currentMediaItem?.mediaId == snapshot.items.getOrNull(snapshot.index)?.mediaId
        val position = if (sameTrack) player.currentPosition.coerceAtLeast(0) else snapshot.positionMs
        val shouldPlay = if (sameTrack) player.playWhenReady else snapshot.playWhenReady
        player.setMediaItems(snapshot.items, snapshot.index.coerceIn(0, snapshot.items.lastIndex), position)
        player.prepare()
        player.playWhenReady = shouldPlay
        syncQueueFromPlayer()
    }

    fun saveQueueAsPlaylist(name: String) {
        val cleanName = name.trim()
        val uris = _state.value.playbackQueue.distinct()
        if (cleanName.isBlank() || uris.isEmpty()) return
        val current = _state.value.toPersisted()
        if (current.playlists.any { it.name.equals(cleanName, true) }) {
            _state.update { it.copy(errorMessage = "You already have a playlist with this name.") }
            return
        }
        saveAndShow(current.copy(playlists = current.playlists + UserPlaylist(UUID.randomUUID().toString(), cleanName, uris)))
        _state.update { it.copy(statusMessage = "Saved $cleanName in Playlists") }
    }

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
        val current = _state.value.toPersisted()
        saveAndShow(current.copy(favorites = current.favorites + selected))
        clearSongSelection()
    }

    fun rejectSelected() {
        val selected = _state.value.selectedSongUris
        if (selected.isEmpty()) return
        val current = _state.value.toPersisted()
        saveAndShow(
            current.copy(
                decisions = current.decisions + selected.associateWith { ReviewDecision.REJECTED },
                history = current.history.filterNot { it.uri in selected },
                swipeOrder = current.swipeOrder.filterNot { it in selected },
                swipeCursor = current.swipeOrder.take(current.swipeCursor).count { it !in selected },
            ),
        )
        clearSongSelection()
    }

    internal val improvements = LibraryImprovements(getApplication(), viewModelScope, state, ::applyLibraryEdits)

    private fun applyLibraryEdits(changes: Map<String, SongRef>) {
        val old = _state.value
        val songs = old.songs.map { changes[it.uri] ?: it }
        saveAndShow(old.toPersisted().copy(songs = songs))
        changes[old.nowPlayingUri]?.let { showCurrentSong(it) }
        player?.takeUnless { isBuildingQueue }?.let { controller ->
            repeat(controller.mediaItemCount) { index ->
                changes[controller.getMediaItemAt(index).mediaId]?.let { updated ->
                    controller.replaceMediaItem(index, mediaItem(updated))
                }
            }
        }
        _state.update { it.copy(statusMessage = "Saved in SwipeTune") }
    }

    fun toggleFavorite(song: SongRef) {
        val current = _state.value.toPersisted()
        val favorites = if (song.uri in current.favorites) current.favorites - song.uri else current.favorites + song.uri
        saveAndShow(current.copy(favorites = favorites))
    }

    fun createPlaylist(name: String): String? {
        val cleanName = name.trim()
        val current = _state.value.toPersisted()
        if (cleanName.isBlank() || current.playlists.any { it.name.equals(cleanName, true) }) return null
        val playlist = UserPlaylist(UUID.randomUUID().toString(), cleanName)
        saveAndShow(current.copy(playlists = current.playlists + playlist))
        return playlist.id
    }

    fun deletePlaylist(id: String) {
        if (id == ACCEPTED_PLAYLIST_ID || id == REJECTED_PLAYLIST_ID) return
        val current = _state.value.toPersisted()
        saveAndShow(current.copy(playlists = current.playlists.filterNot { it.id == id }))
    }

    fun addToPlaylists(ids: Set<String>, uris: List<String>, newName: String = "") {
        val current = _state.value.toPersisted()
        val playable = _state.value.visibleSongs.mapTo(hashSetOf(), SongRef::uri)
        val songs = uris.filter(playable::contains).distinct()
        if (songs.isEmpty()) return
        val updated = current.playlists.addSongs(ids, songs)
        val name = newName.trim()
        val result = if (name.isEmpty()) updated else updated + UserPlaylist(UUID.randomUUID().toString(), name, songs)
        val destinations = result.filter { it.id in ids || it.id == result.last().id && name.isNotEmpty() }
        if (result != current.playlists) saveAndShow(current.copy(playlists = result))
        val label = destinations.singleOrNull()?.name ?: "${destinations.size} playlists"
        _state.update { it.copy(statusMessage = if (result == current.playlists) "Already added" else "Added to $label") }
    }

    fun removeFromPlaylist(playlistId: String, song: SongRef) {
        val current = _state.value.toPersisted()
        saveAndShow(
            current.copy(
                playlists = current.playlists.map { playlist ->
                    if (playlist.id == playlistId) playlist.copy(songUris = playlist.songUris - song.uri) else playlist
                },
            ),
        )
    }

    fun movePlaylistSong(playlistId: String, fromIndex: Int, toIndex: Int) {
        val current = _state.value.toPersisted()
        saveAndShow(current.copy(playlists = current.playlists.map { playlist ->
            if (playlist.id != playlistId || fromIndex !in playlist.songUris.indices || toIndex !in playlist.songUris.indices) playlist
            else playlist.copy(songUris = playlist.songUris.toMutableList().apply { add(toIndex, removeAt(fromIndex)) })
        }))
    }

    fun duplicatePlaylist(playlistId: String) {
        val current = _state.value.toPersisted()
        val source = current.playlists.firstOrNull { it.id == playlistId } ?: return
        saveAndShow(
            current.copy(
                playlists = current.playlists + source.copy(
                    id = UUID.randomUUID().toString(),
                    name = "${source.name} copy",
                ),
            ),
        )
    }

    fun quickFillPlaylist(playlistId: String) {
        val current = _state.value.toPersisted()
        val source = current.playlists.firstOrNull { it.id == playlistId } ?: return
        val existing = source.songUris.toSet()
        val visible = _state.value.visibleSongs
        val existingSongs = visible.filter { it.uri in existing }
        val artists = existingSongs.map { it.artist }.toSet()
        val albums = existingSongs.map { it.album }.toSet()
        val additions = visible.asSequence()
            .filter { it.uri !in existing && (it.artist in artists || it.album in albums) }
            .map(SongRef::uri)
            .take(25)
            .toList()
        if (additions.isEmpty()) _state.update { it.copy(statusMessage = "No more songs by these artists or from these albums") }
        else addToPlaylists(setOf(playlistId), additions)
    }

    fun setPlaylistCover(playlistId: String, uri: Uri) {
        val current = _state.value.toPersisted()
        saveAndShow(current.copy(playlists = current.playlists.map {
            if (it.id == playlistId) it.copy(coverUri = uri.toString()) else it
        }))
    }

    fun exportPlaylist(playlistId: String, destination: Uri) {
        val state = _state.value
        val playlist = state.playlists.firstOrNull { it.id == playlistId } ?: return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { m3uManager.export(destination, playlist, state.songs) } }
                .onSuccess { _state.update { it.copy(statusMessage = "Playlist exported") } }
                .onFailure { error -> _state.update { it.copy(errorMessage = error.message ?: "Could not export playlist") } }
        }
    }

    fun importPlaylist(source: Uri) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { m3uManager.import(source, _state.value.songs) } }
                .onSuccess { (name, uris) ->
                    val current = _state.value.toPersisted()
                    // Same uniqueness rule as createPlaylist, but suffix instead of refusing the import.
                    val unique = M3uPaths.uniqueName(name.trim(), current.playlists.map(UserPlaylist::name))
                    saveAndShow(current.copy(playlists = current.playlists + UserPlaylist(UUID.randomUUID().toString(), unique, uris)))
                    _state.update { it.copy(statusMessage = "Imported ${uris.size} songs") }
                }
                .onFailure { error -> _state.update { it.copy(errorMessage = error.message ?: "Could not import playlist") } }
        }
    }

    fun cachedArtwork(song: SongRef) = repository.cachedArt(song)

    suspend fun loadArtwork(song: SongRef, large: Boolean) = withContext(artworkDispatcher) {
        runCatching { repository.artwork(song, thumbnail = !large) }.getOrNull()
    }

    fun setThemeMode(mode: ThemeMode) {
        saveAndShow(_state.value.toPersisted().copy(themeMode = mode))
    }

    fun setDynamicColor(enabled: Boolean) {
        saveAndShow(_state.value.toPersisted().copy(dynamicColor = enabled))
    }

    fun setArtworkAtmosphere(enabled: Boolean) = saveAndShow(_state.value.toPersisted().copy(artworkAtmosphere = enabled))
    fun setExpressiveMotion(enabled: Boolean) = saveAndShow(_state.value.toPersisted().copy(expressiveMotion = enabled))
    fun setAlbumSort(sort: AlbumSort) {
        if (_state.value.albumSort != sort) saveAndShow(_state.value.toPersisted().copy(albumSort = sort))
    }

    fun setCompactLibraryRows(enabled: Boolean) = saveAndShow(_state.value.toPersisted().copy(compactLibraryRows = enabled))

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

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(statusMessage = "Creating backup…", errorMessage = null) }
            runCatching {
                // The backup is produced from Room, so it must include the latest change.
                check(flushSaves()) { "Couldn’t save your latest changes, so no backup was created." }
                withContext(Dispatchers.IO) { backupManager.export(uri) }
            }
                .onSuccess { _state.update { it.copy(statusMessage = "Backup saved") } }
                .onFailure { error -> _state.update { it.copy(statusMessage = null, errorMessage = error.message ?: "Could not create backup") } }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(statusMessage = "Checking backup…", errorMessage = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    saveLock.withLock {
                        check(writePendingLocked()) { "Couldn’t save your latest changes, so the backup wasn’t restored." }
                        // The library state and its play history are replaced in one transaction, so
                        // the play-history marker always describes the state that is stored with it.
                        backupManager.restore(uri) { restored -> store.write(persisted, restored) }
                            .also { persisted = it }
                    }
                }
            }
                .onSuccess { restored ->
                    saveAndShow(restored)
                    _state.update {
                        it.copy(
                            playbackPreferences = playbackPreferencesStore.load(),
                            statusMessage = "Backup restored",
                        )
                    }
                    // Match the restored songs to this device's files right away.
                    scanDeviceLibrary(announce = false)
                }
                .onFailure { error -> _state.update { it.copy(statusMessage = null, errorMessage = error.message ?: "Could not restore backup") } }
        }
    }

    fun importLyrics(uri: Uri) {
        val trackUri = _state.value.nowPlayingUri ?: return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { lyricsRepository.import(trackUri, uri) } }
                .onSuccess { lines -> _state.update { it.copy(lyrics = lines, statusMessage = "Lyrics imported") } }
                .onFailure { error -> _state.update { it.copy(errorMessage = error.message ?: "Could not import lyrics") } }
        }
    }

    fun rescanLibrary() {
        scanDeviceLibrary()
    }

    fun decide(decision: ReviewDecision) {
        val current = _state.value.toPersisted()
        if (current.swipeOrder.getOrNull(current.swipeCursor) == null) return
        val next = ReviewQueue.applyDecision(current, decision)
        saveAndShow(next)
        _state.value.currentSwipeSong?.let(::playReviewSong) ?: run {
            player?.pause()
            player?.clearMediaItems()
            clearNowPlaying()
        }
    }

    fun undo() {
        val current = _state.value.toPersisted()
        if (current.history.isEmpty()) return
        val next = ReviewQueue.undo(current)
        saveAndShow(next)
        _state.value.currentSwipeSong?.let(::playReviewSong)
    }

    fun restore(song: SongRef) {
        clearReviewDecision(song)
        _state.update { it.copy(statusMessage = "Restored to library") }
    }

    fun restartReview() {
        val current = _state.value.toPersisted()
        val order = ReviewQueue.create(current.songs, current.decisions)
        saveAndShow(current.copy(swipeOrder = order, swipeCursor = 0, history = emptyList()))
    }

    fun requestDeleteRejected() = requestDeleteSongs(_state.value.rejectedSongs)

    fun requestDeleteSong(song: SongRef) = requestDeleteSongs(listOf(song))

    private fun requestDeleteSongs(songs: List<SongRef>) {
        if (_state.value.isDeleting || songs.isEmpty()) return
        if (_state.value.mediaStoreVersion != repository.mediaStoreVersion()) {
            // Restored or rebuilt state hasn't been matched to this device's files yet.
            _state.update { it.copy(errorMessage = "SwipeTune is still matching your library to the files on this device. Try again after the scan.") }
            scanDeviceLibrary(announce = true)
            return
        }
        viewModelScope.launch {
            val distinct = songs.distinctBy(SongRef::uri)
            _state.update { it.copy(isDeleting = true, statusMessage = "Preparing deletion…", errorMessage = null) }
            val direct = withContext(Dispatchers.IO) {
                distinct.filter(repository::canDeleteDirectly).filter(repository::deleteDocument)
            }
            val directlyDeletedUris = direct.mapTo(hashSetOf(), SongRef::uri)
            val remaining = distinct.filterNot { it.uri in directlyDeletedUris }
            if (remaining.isEmpty()) {
                finishDeletion(direct, distinct.size)
                return@launch
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val intentSender = runCatching {
                    MediaStore.createDeleteRequest(
                        getApplication<Application>().contentResolver,
                        remaining.map { Uri.parse(it.uri) },
                    ).intentSender
                }.getOrNull()
                if (intentSender != null) {
                    pendingDeletion = PendingDeletion(remaining, direct, distinct.size)
                    _state.update { it.copy(statusMessage = "Confirm deletion with Android") }
                    _deleteRequests.send(intentSender)
                    return@launch
                }
            }

            val legacyDeleted = withContext(Dispatchers.IO) { remaining.filter(repository::deleteMediaStore) }
            finishDeletion(direct + legacyDeleted, distinct.size)
        }
    }

    fun completeDeleteRequest(approved: Boolean) {
        val pending = pendingDeletion ?: return
        pendingDeletion = null
        if (approved) {
            finishDeletion(pending.directlyDeleted + pending.awaitingApproval, pending.requestedCount)
        } else {
            finishDeletion(pending.directlyDeleted, pending.requestedCount, canceled = true)
        }
    }

    private fun finishDeletion(deleted: List<SongRef>, requestedCount: Int, canceled: Boolean = false) {
        val deletedUris = deleted.mapTo(hashSetOf(), SongRef::uri)
        val deletedCurrentTrack = _state.value.nowPlayingUri in deletedUris
        val current = _state.value.toPersisted()
        saveAndShow(
            current.copy(
                swipeCursor = current.swipeOrder.take(current.swipeCursor).count { it !in deletedUris },
                songs = current.songs.filterNot { it.uri in deletedUris },
                decisions = current.decisions.filterKeys { it !in deletedUris },
                swipeOrder = current.swipeOrder.filterNot { it in deletedUris },
                history = current.history.filterNot { it.uri in deletedUris },
                favorites = current.favorites.filterNot { it in deletedUris }.toSet(),
                playlists = current.playlists.map { playlist ->
                    playlist.copy(songUris = playlist.songUris.filterNot { it in deletedUris })
                },
            ),
        )
        if (deletedCurrentTrack) {
            player?.stop()
            player?.clearMediaItems()
            clearNowPlaying()
        }
        _state.update {
            it.copy(
                isDeleting = false,
                statusMessage = when {
                    canceled && deleted.isEmpty() -> "Deletion canceled"
                    canceled -> "Deleted ${deleted.size} files; remaining deletion canceled"
                    deleted.size == requestedCount -> "Deleted ${deleted.size} ${if (deleted.size == 1) "file" else "files"}"
                    else -> "Deleted ${deleted.size} of $requestedCount files"
                },
            )
        }
    }

    fun clearMessage() = _state.update { it.copy(statusMessage = null, errorMessage = null) }

    fun dismissRecoveryNotice() = _state.update { it.copy(recoveryNotice = null) }

    /**
     * Writes the newest snapshot to Room as a targeted diff (a swipe is a few rows, not the library).
     * Returns false when it couldn't; failures are shown, never thrown.
     */
    private suspend fun flushSaves(): Boolean = withContext(Dispatchers.IO) {
        saveLock.withLock { writePendingLocked() }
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

    /**
     * Writes a scan's file details only once the merged library state is in Room: until then the
     * tracks table holds the details the next merge checks files against (see [PendingIndex]).
     */
    private suspend fun indexAfterSave(scan: MusicRepository.LibraryScan) {
        try {
            // Under the save lock, so no newer snapshot (one that removed a song) is saved before
            // the index is written from this one.
            withContext(Dispatchers.IO) {
                saveLock.withLock {
                    if (writePendingLocked()) scan.index.commit(persisted.songs.associateBy(SongRef::uri))
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Only browsing details (Android Auto, folders) are stale; the next scan writes them again.
            android.util.Log.e("SwipeTune", "Couldn't index the library", error)
        }
    }

    private suspend fun reportSaveFailure(message: String, error: Exception) {
        android.util.Log.e("SwipeTune", message, error)
        withContext(Dispatchers.Main) {
            _state.update { it.copy(errorMessage = "$message. ${error.message ?: "Try again."}") }
        }
    }

    private fun saveAndShow(persisted: PersistedState) {
        val playback = _state.value
        _state.value = persisted.toUiState().copy(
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

    private suspend fun mergeScannedLibrary(songs: List<SongRef>, folderUri: String?, mediaStoreVersion: String?): PersistedState {
        val old = _state.value
        if (scanLooksUnavailable(old.songs, songs)) throw LibraryUnavailable()
        val saved = old.toPersisted()
        // Not while Room is unreadable: the merged state won't be saved, so nothing may move history or lyrics.
        if (savesDisabled) return reconcileLibrary(saved, songs, folderUri, mediaStoreVersion)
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

    private fun playQueue(songs: List<SongRef>, start: SongRef, autoplay: Boolean) {
        if (songs.isEmpty()) return
        val player = player ?: run {
            _state.update { it.copy(errorMessage = "The player is still starting. Try again in a moment.") }
            return
        }
        queueBuildJob?.cancel()
        val generation = ++queueBuildGeneration
        isBuildingQueue = true
        queueUndo = null
        _positionMs.value = 0
        val startIndex = songs.indexOfFirst { it.uri == start.uri }.coerceAtLeast(0)
        val queueUris = songs.map(SongRef::uri)
        val initialStart = (startIndex - QUEUE_START_WINDOW).coerceAtLeast(0)
        queueOffset = initialStart
        _state.update {
            it.copy(
                nowPlayingUri = start.uri,
                metadata = TrackMetadata(start.title, start.artist, start.album, repository.cachedArt(start)),
                durationMs = start.durationMs,
                playbackQueue = queueUris,
                queueIndex = startIndex,
                canUndoQueue = false,
                errorMessage = null,
            )
        }

        val immediateAfterEnd = (startIndex + 1 + QUEUE_START_WINDOW).coerceAtMost(songs.size)
        metadataJob?.cancel()
        metadataJob = null
        player.setMediaItems(songs.subList(initialStart, immediateAfterEnd).map(::mediaItem), startIndex - initialStart, 0)
        player.prepare()
        player.playWhenReady = autoplay
        if (metadataJob == null) showCurrentSong(start)

        val hasDeferredItems = initialStart > 0 || immediateAfterEnd < songs.size
        isBuildingQueue = hasDeferredItems
        if (!hasDeferredItems) return

        queueBuildJob = viewModelScope.launch {
            try {
                // Let the selected row, artwork, and transport state settle before
                // sending the rest of a very large queue across the media session.
                delay(500)
                var cursor = immediateAfterEnd
                while (cursor < songs.size && generation == queueBuildGeneration) {
                    val end = (cursor + QUEUE_CHUNK_SIZE).coerceAtMost(songs.size)
                    val items = withContext(Dispatchers.Default) { songs.subList(cursor, end).map(::mediaItem) }
                    player.addMediaItems(items)
                    cursor = end
                    delay(64)
                }

                var beforeEnd = initialStart
                while (beforeEnd > 0 && generation == queueBuildGeneration) {
                    val beforeStart = (beforeEnd - QUEUE_CHUNK_SIZE).coerceAtLeast(0)
                    val items = withContext(Dispatchers.Default) { songs.subList(beforeStart, beforeEnd).map(::mediaItem) }
                    queueOffset = beforeStart
                    player.addMediaItems(0, items)
                    beforeEnd = beforeStart
                    delay(64)
                }
            } finally {
                if (generation == queueBuildGeneration) {
                    isBuildingQueue = false
                    syncQueueFromPlayer()
                }
            }
        }
    }

    private fun cancelQueueBuild() {
        queueOffset = 0
        queueBuildGeneration++
        queueBuildJob?.cancel()
        queueBuildJob = null
        isBuildingQueue = false
    }

    private fun showCurrentSong(song: SongRef) {
        metadataJob?.cancel()
        _positionMs.value = player?.currentPosition?.coerceAtLeast(0) ?: 0L
        _state.update {
            it.copy(
                nowPlayingUri = song.uri,
                metadata = TrackMetadata(song.title, song.artist, song.album, repository.cachedArt(song)),
                lyrics = emptyList(),
            )
        }
        metadataJob = viewModelScope.launch {
            val metadata = runCatching { withContext(Dispatchers.IO) { repository.metadata(song) } }
                .getOrElse { TrackMetadata(song.title, song.artist, song.album) }
            val lyrics = withContext(Dispatchers.IO) { lyricsRepository.load(song.uri) }
            if (_state.value.nowPlayingUri == song.uri) {
                _state.update { current ->
                    current.copy(
                        metadata = metadata,
                        lyrics = lyrics,
                    )
                }
            }
        }
    }

    private fun showSongPreview(index: Int) {
        val player = player ?: return
        if (index !in 0 until player.mediaItemCount) return
        _positionMs.value = 0
        val uri = player.getMediaItemAt(index).mediaId
        val song = _state.value.song(uri) ?: return
        _state.update {
            it.copy(
                nowPlayingUri = song.uri,
                metadata = TrackMetadata(song.title, song.artist, song.album, repository.cachedArt(song)),
                durationMs = song.durationMs,
                lyrics = emptyList(),
            )
        }
    }

    private fun updatePlaybackPosition() {
        val player = player ?: return
        _positionMs.value = player.currentPosition.coerceAtLeast(0)
        val duration = player.duration.takeIf { it > 0 } ?: _state.value.durationMs
        if (_state.value.durationMs != duration || _state.value.isPlaying != player.isPlaying) {
            _state.update { it.copy(isPlaying = player.isPlaying, durationMs = duration) }
        }
    }

    private fun clearNowPlaying() {
        metadataJob?.cancel()
        metadataJob = null
        _positionMs.value = 0
        cancelQueueBuild()
        _state.update {
            it.copy(
                nowPlayingUri = null,
                metadata = null,
                isPlaying = false,
                durationMs = 0,
                playbackQueue = emptyList(),
                queueIndex = -1,
                canUndoQueue = false,
                lyrics = emptyList(),
            )
        }
    }

    override fun onCleared() {
        cancelQueueBuild()
        stopObservingDeviceLibrary()
        player?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture)
        player = null
    }

    private fun attachPlayer(controller: MediaController) {
        player = controller
        controller.addListener(playerListener)
        syncQueueFromPlayer()
        if (reviewModeActive) enterReviewMode()
        val currentUri = controller.currentMediaItem?.mediaId?.takeIf(String::isNotBlank)
        currentUri?.let { uri -> _state.value.song(uri)?.let(::showCurrentSong) }
        _state.update {
            it.copy(
                isPlaying = controller.isPlaying,
                shuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = controller.repeatMode.toAppRepeatMode(),
                errorMessage = null,
            )
        }
        updatePlaybackPosition()
    }

    private fun syncQueueFromPlayer() {
        val player = player ?: return
        val queueUris = buildList {
            repeat(player.mediaItemCount) { index ->
                player.getMediaItemAt(index).mediaId.takeIf(String::isNotBlank)?.let(::add)
            }
        }
        _state.update {
            it.copy(playbackQueue = queueUris, queueIndex = player.currentMediaItemIndex, canUndoQueue = queueUndo != null)
        }
    }

    private fun mediaItem(song: SongRef): MediaItem = MediaItem.Builder()
        .setUri(song.uri)
        .setMediaId(song.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.artist)
                .setAlbumTitle(song.album)
                .setDiscNumber(song.discNumber.takeIf { it > 0 })
                .setTrackNumber(song.trackNumber.takeIf { it > 0 })
                .build(),
        )
        .build()

    private fun rememberQueueForUndo(player: Player) {
        queueUndo = QueueSnapshot(
            items = List(player.mediaItemCount, player::getMediaItemAt),
            index = player.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = player.currentPosition.coerceAtLeast(0),
            playWhenReady = player.playWhenReady,
        )
    }
}

private const val QUEUE_START_WINDOW = 32
private const val QUEUE_CHUNK_SIZE = 128
private const val FOREGROUND_REFRESH_COOLDOWN_MS = 60_000L

private data class PendingDeletion(
    val awaitingApproval: List<SongRef>,
    val directlyDeleted: List<SongRef>,
    val requestedCount: Int,
)

private fun PersistedState.toUiState() = AppUiState(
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

private fun AppUiState.toPersisted() = PersistedState(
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

private fun Int.toAppRepeatMode(): RepeatMode = when (this) {
    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
    else -> RepeatMode.OFF
}

private data class NormalPlaybackSnapshot(
    val items: List<MediaItem>,
    val index: Int,
    val positionMs: Long,
    val playWhenReady: Boolean,
    val shuffle: Boolean,
    val repeatMode: Int,
)

private data class QueueSnapshot(
    val items: List<MediaItem>,
    val index: Int,
    val positionMs: Long,
    val playWhenReady: Boolean,
)

private fun AppUiState.selectedSongs(): List<SongRef> = visibleSongs.filter { it.uri in selectedSongUris }
