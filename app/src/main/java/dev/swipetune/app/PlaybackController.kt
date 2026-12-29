package dev.swipetune.app

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the Media3 [MediaController]: building and editing the queue, transport controls,
 * now-playing metadata and the review-mode playback swap.
 * [MusicViewModel] owns [state]; this class only reads and updates it.
 */
internal class PlaybackController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val store: SessionStore,
    private val repository: MusicRepository,
    private val lyricsRepository: LyricsRepository,
) {
    var player: MediaController? = null
        private set
    private val _positionMs = MutableStateFlow(0L)
    val positionMs = _positionMs.asStateFlow()
    private var metadataJob: Job? = null
    private var queueOffset = 0
    private var queueBuildJob: Job? = null
    private var queueBuildGeneration = 0
    private var isBuildingQueue = false
    private var queueUndo: QueueSnapshot? = null
    private var reviewModeActive = false
    private var normalPlayback: NormalPlaybackSnapshot? = null

    private val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                state.update { it.copy(isPlaying = isPlaying) }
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
                val song = state.value.song(uri) ?: return
                showCurrentSong(song)
                val index = player?.currentMediaItemIndex ?: return
                state.update { it.copy(queueIndex = index + queueOffset) }
                updatePlaybackPosition()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                state.update { it.copy(repeatMode = repeatMode.toAppRepeatMode()) }
            }

            override fun onPlayerError(error: PlaybackException) {
                state.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = "Could not play this file. It may have moved or become unavailable.",
                    )
                }
            }
        }

    fun play(song: SongRef, autoplay: Boolean) {
        playQueue(state.value.visibleSongs, song, autoplay)
    }

    fun playReviewSong(song: SongRef) = playQueue(listOf(song), song, autoplay = true)

    fun playCollection(songs: List<SongRef>, start: SongRef?) {
        val first = start ?: songs.firstOrNull() ?: return
        playQueue(songs, first, autoplay = true)
    }

    fun playCurrentSwipe() {
        state.value.currentSwipeSong?.let(::playReviewSong)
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
        val snapshot = state.value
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
        val visibleUris = state.value.visibleSongs.mapTo(hashSetOf(), SongRef::uri)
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
            state.value.song(uri)?.let(::showCurrentSong)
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
        val songs = state.value.visibleSongs.shuffled()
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
        scope.launch {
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
        state.update { it.copy(statusMessage = "Playing next · ${songCount(songs.size)}") }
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
        state.update { it.copy(statusMessage = "Added ${songCount(songs.size)} to queue") }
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

    /** Swaps edited songs into the player's timeline, unless a queue is still streaming in. */
    fun replaceEditedItems(changes: Map<String, SongRef>) {
        player?.takeUnless { isBuildingQueue }?.let { controller ->
            repeat(controller.mediaItemCount) { index ->
                changes[controller.getMediaItemAt(index).mediaId]?.let { updated ->
                    controller.replaceMediaItem(index, mediaItem(updated))
                }
            }
        }
    }

    private fun playQueue(songs: List<SongRef>, start: SongRef, autoplay: Boolean) {
        if (songs.isEmpty()) return
        val player = player ?: run {
            state.update { it.copy(errorMessage = "The player is still starting. Try again in a moment.") }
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
        state.update {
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

        queueBuildJob = scope.launch {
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

    fun cancelQueueBuild() {
        queueOffset = 0
        queueBuildGeneration++
        queueBuildJob?.cancel()
        queueBuildJob = null
        isBuildingQueue = false
    }

    fun showCurrentSong(song: SongRef) {
        metadataJob?.cancel()
        _positionMs.value = player?.currentPosition?.coerceAtLeast(0) ?: 0L
        state.update {
            it.copy(
                nowPlayingUri = song.uri,
                metadata = TrackMetadata(song.title, song.artist, song.album, repository.cachedArt(song)),
                lyrics = emptyList(),
            )
        }
        metadataJob = scope.launch {
            val metadata = runCatching { withContext(Dispatchers.IO) { repository.metadata(song) } }
                .getOrElse { TrackMetadata(song.title, song.artist, song.album) }
            val lyrics = withContext(Dispatchers.IO) { lyricsRepository.load(song.uri) }
            if (state.value.nowPlayingUri == song.uri) {
                state.update { current ->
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
        val song = state.value.song(uri) ?: return
        state.update {
            it.copy(
                nowPlayingUri = song.uri,
                metadata = TrackMetadata(song.title, song.artist, song.album, repository.cachedArt(song)),
                durationMs = song.durationMs,
                lyrics = emptyList(),
            )
        }
    }

    fun updatePlaybackPosition() {
        val player = player ?: return
        _positionMs.value = player.currentPosition.coerceAtLeast(0)
        val duration = player.duration.takeIf { it > 0 } ?: state.value.durationMs
        if (state.value.durationMs != duration || state.value.isPlaying != player.isPlaying) {
            state.update { it.copy(isPlaying = player.isPlaying, durationMs = duration) }
        }
    }

    fun clearNowPlaying() {
        metadataJob?.cancel()
        metadataJob = null
        _positionMs.value = 0
        cancelQueueBuild()
        state.update {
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

    /** Detaches from the controller; the caller releases the controller future. */
    fun detachPlayer() {
        player?.removeListener(playerListener)
    }

    fun clearPlayer() {
        player = null
    }

    fun attachPlayer(controller: MediaController) {
        player = controller
        controller.addListener(playerListener)
        syncQueueFromPlayer()
        if (reviewModeActive) enterReviewMode()
        val currentUri = controller.currentMediaItem?.mediaId?.takeIf(String::isNotBlank)
        currentUri?.let { uri -> state.value.song(uri)?.let(::showCurrentSong) }
        state.update {
            it.copy(
                isPlaying = controller.isPlaying,
                shuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = controller.repeatMode.toAppRepeatMode(),
                // Clear connection errors, but keep a startup recovery notice visible.
                errorMessage = it.errorMessage?.takeIf { message -> message == store.recoveryNotice },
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
        state.update {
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
