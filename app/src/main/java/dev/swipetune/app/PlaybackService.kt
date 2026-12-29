package dev.swipetune.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.glance.appwidget.updateAll
import kotlin.math.min
import kotlin.math.pow

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private lateinit var playbackStore: PlaybackStore
    private lateinit var libraryDao: LibraryDao
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioEffects = AudioEffectsController()
    private lateinit var featureStore: PlaybackPreferencesStore
    private var historyTrackUri: String? = null
    private var historyStartedAtMs: Long = 0
    private var historyPlayingSinceMs: Long = 0
    private var historyListenedMs: Long = 0
    private var replayGainVolume = 1f
    private val handler = Handler(Looper.getMainLooper())
    private var persistJob: kotlinx.coroutines.Job? = null
    private var queueDirty = false
    private var widgetItem: MediaItem? = null
    private var fadeSeconds = 0
    private var consecutiveErrors = 0
    private val persistPlayback = Runnable { persistPlaybackAsync() }
    private val persistPosition = object : Runnable {
        override fun run() {
            val player = mediaSession?.player?.takeIf { it.isPlaying } ?: return
            if (!queueDirty) playbackStore.checkpoint(player)
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val renderersFactory = DefaultRenderersFactory(this)
            // Use Android's fast native codecs for common formats. FFmpeg remains
            // available as a fallback for formats the platform cannot decode.
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        playbackStore = PlaybackStore(this)
        featureStore = PlaybackPreferencesStore(this)
        libraryDao = SwipeTuneDatabase.get(this).libraryDao()
        val snapshot = playbackStore.load()
        val preferences = featureStore.load()
        fadeSeconds = preferences.crossfadeSeconds
        applyOffloadPreferences(player, preferences)
        if (snapshot.items.isNotEmpty()) {
            player.setMediaItems(snapshot.items, snapshot.currentIndex, snapshot.positionMs)
            player.shuffleModeEnabled = snapshot.shuffleEnabled
            player.repeatMode = snapshot.repeatMode
            player.prepare()
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (reason == androidx.media3.common.Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    queueDirty = true
                    persistJob?.cancel()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // A moved or undecodable file used to stop the whole queue. Skip it, but give up
                // after a run of failures so a broken queue (e.g. storage removed) can't spin.
                if (consecutiveErrors++ < MAX_CONSECUTIVE_SKIPS && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.removeCallbacks(persistPosition)
                if (isPlaying) {
                    consecutiveErrors = 0
                    handler.postDelayed(persistPosition, 5_000)
                    if (historyTrackUri == null) beginHistory(player.currentMediaItem?.mediaId)
                    historyPlayingSinceMs = System.currentTimeMillis()
                    audioEffects.apply(player.audioSessionId, featureStore.load())
                    scheduleSleepTimer()
                    if (fadeSeconds > 0) handler.post(playbackFade)
                } else {
                    accumulateHistoryTime()
                    handler.removeCallbacks(playbackFade)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                finishHistory(completed = reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                beginHistory(mediaItem?.mediaId)
                replayGainVolume = 1f
                player.volume = 1f
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioEffects.apply(audioSessionId, featureStore.load())
            }

            override fun onTracksChanged(tracks: Tracks) {
                // Container tags (M4A freeform atoms, FLAC and MP3 headers) only arrive as the selected
                // format's static metadata, never through onMetadata. An untagged track gets unity gain.
                applyReplayGain(replayGainTrackDb(tracks.selectedAudioMetadata()))
            }

            override fun onMetadata(metadata: Metadata) {
                // In-stream tags can still carry a gain; their absence says nothing about the track.
                replayGainTrackDb(metadata)?.let(::applyReplayGain)
            }

            private fun applyReplayGain(gainDb: Float?) {
                if (!featureStore.load().replayGainEnabled) return
                replayGainVolume = replayGainFactor(gainDb)
                player.volume = replayGainVolume
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) finishHistory(completed = true)
            }
            override fun onEvents(
                player: androidx.media3.common.Player,
                events: androidx.media3.common.Player.Events,
            ) {
                if (
                    events.containsAny(
                        androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION,
                        androidx.media3.common.Player.EVENT_TIMELINE_CHANGED,
                        androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        androidx.media3.common.Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        androidx.media3.common.Player.EVENT_REPEAT_MODE_CHANGED,
                        androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY,
                    )
                ) {
                    handler.removeCallbacks(persistPlayback)
                    handler.postDelayed(persistPlayback, 700)
                }
            }
        })
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mediaSession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()
        widgetItem = player.currentMediaItem
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_REFRESH_FEATURES) {
            mediaSession?.player?.let { player ->
                player as ExoPlayer
                val preferences = featureStore.load()
                audioEffects.apply(player.audioSessionId, preferences)
                applyOffloadPreferences(player, preferences)
                fadeSeconds = preferences.crossfadeSeconds
                handler.removeCallbacks(playbackFade)
                if (fadeSeconds > 0 && player.isPlaying) handler.post(playbackFade)
                else player.volume = replayGainVolume
                if (!preferences.replayGainEnabled) {
                    replayGainVolume = 1f
                    player.volume = 1f
                }
            }
            scheduleSleepTimer()
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> mediaSession?.player?.let { if (it.isPlaying) it.pause() else it.play() }
            ACTION_NEXT -> mediaSession?.player?.seekToNextMediaItem()
            ACTION_PREVIOUS -> mediaSession?.player?.seekToPreviousMediaItem()
        }
        return result
    }

    override fun onDestroy() {
        handler.removeCallbacks(persistPosition)
        handler.removeCallbacks(persistPlayback)
        handler.removeCallbacks(sleepTimer)
        handler.removeCallbacks(playbackFade)
        finishHistory(completed = false)
        mediaSession?.run {
            persistJob?.cancel()
            if (queueDirty) playbackStore.publish(playbackStore.encode(playbackStore.capture(player)))
            else playbackStore.checkpoint(player)
            player.release()
            release()
        }
        mediaSession = null
        audioEffects.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun persistPlaybackAsync() {
        val player = mediaSession?.player ?: return
        if (!queueDirty) {
            playbackStore.checkpoint(player)
            updateWidget(player.currentMediaItem)
            return
        }
        if (persistJob?.isActive == true) return
        val snapshot = playbackStore.capture(player)
        persistJob = serviceScope.launch {
            val encoded = playbackStore.encode(snapshot)
            // A playlist edit cancels this job before it can publish obsolete items.
            withContext(Dispatchers.Main.immediate) {
                playbackStore.publish(encoded)
                queueDirty = false
                playbackStore.checkpoint(player)
                updateWidget(player.currentMediaItem)
            }
        }
    }

    private fun updateWidget(item: MediaItem?) {
        if (widgetItem == item) return
        widgetItem = item
        serviceScope.launch { PlaybackWidget().updateAll(this@PlaybackService) }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = completed(
            LibraryResult.ofItem(folder(ROOT, "SwipeTune", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), params),
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = asyncResult {
            // Page in SQL: a large library never loads more than one page per request.
            val limit = pageSize.coerceAtLeast(1)
            val offset = (page.toLong() * limit).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            val items = when {
                parentId == ROOT -> rootFolders().drop(offset).take(limit)
                parentId == SONGS -> libraryDao.tracks(limit, offset).map(::playable)
                parentId == ALBUMS -> libraryDao.albums(limit, offset).map {
                    // Same-titled albums by different artists are only told apart by their credit.
                    folder("album:${it.albumKey}", it.title, MediaMetadata.MEDIA_TYPE_ALBUM, artist = it.artist)
                }
                parentId == ARTISTS -> libraryDao.artists(limit, offset).map { folder("artist:${it.artist}", it.artist, MediaMetadata.MEDIA_TYPE_ARTIST) }
                parentId == GENRES -> libraryDao.genres(limit, offset).map { folder("genre:${it.genre}", it.genre, MediaMetadata.MEDIA_TYPE_GENRE) }
                parentId == FOLDERS -> libraryDao.folders(limit, offset).map { folder("folder:${it.folderPath}", it.folderName, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED) }
                parentId.startsWith("album:") -> libraryDao.albumTracks(parentId.removePrefix("album:"), limit, offset).map(::playable)
                parentId.startsWith("artist:") -> libraryDao.artistTracks(parentId.removePrefix("artist:"), limit, offset).map(::playable)
                parentId.startsWith("genre:") -> libraryDao.genreTracks(parentId.removePrefix("genre:"), limit, offset).map(::playable)
                parentId.startsWith("folder:") -> libraryDao.folderTracks(parentId.removePrefix("folder:"), limit, offset).map(::playable)
                else -> emptyList()
            }
            LibraryResult.ofItemList(items, params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = asyncResult {
            val item = if (mediaId.startsWith("content:") || mediaId.startsWith("file:")) {
                libraryDao.track(mediaId)?.let(::playable)
            } else null
            item?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            serviceScope.launch {
                val count = runCatching { libraryDao.searchCount(query) }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
            }
            return completed(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = asyncResult {
            val limit = pageSize.coerceAtLeast(1)
            val offset = (page.toLong() * limit).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            LibraryResult.ofItemList(libraryDao.searchTracks(query, limit, offset).map(::playable), params)
        }

        private fun rootFolders(): List<MediaItem> = listOf(
            folder(SONGS, "Songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            folder(ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
            folder(ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
            folder(GENRES, "Genres", MediaMetadata.MEDIA_TYPE_FOLDER_GENRES),
            folder(FOLDERS, "Folders", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
        )
    }

    private fun folder(id: String, title: String, mediaType: Int, artist: String? = null): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumArtist(artist)
                .setSubtitle(artist)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(mediaType)
                .build(),
        )
        .build()

    private fun playable(track: TrackEntity): MediaItem = MediaItem.Builder()
        .setMediaId(track.uri)
        .setUri(track.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artistDisplay)
                .setAlbumTitle(track.albumTitle)
                .setDiscNumber(track.discNumber.takeIf { it > 0 })
                .setTrackNumber(track.trackNumber.takeIf { it > 0 })
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()

    private fun <T> completed(value: T): ListenableFuture<T> = SettableFuture.create<T>().apply { set(value) }

    private fun <T> asyncResult(block: suspend () -> T): ListenableFuture<T> = SettableFuture.create<T>().also { future ->
        serviceScope.launch {
            runCatching { block() }.onSuccess(future::set).onFailure(future::setException)
        }
    }

    private fun scheduleSleepTimer() {
        handler.removeCallbacks(sleepTimer)
        val deadline = featureStore.load().sleepDeadlineMs
        if (deadline <= 0) return
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0) sleepTimer.run() else handler.postDelayed(sleepTimer, remaining)
    }

    private fun beginHistory(uri: String?) {
        if (uri.isNullOrBlank()) return
        historyTrackUri = uri
        historyStartedAtMs = System.currentTimeMillis()
        historyPlayingSinceMs = if (mediaSession?.player?.isPlaying == true) historyStartedAtMs else 0
        historyListenedMs = 0
    }

    private fun accumulateHistoryTime() {
        if (historyPlayingSinceMs <= 0) return
        historyListenedMs += (System.currentTimeMillis() - historyPlayingSinceMs).coerceAtLeast(0)
        historyPlayingSinceMs = 0
    }

    private fun finishHistory(completed: Boolean) {
        val uri = historyTrackUri ?: return
        accumulateHistoryTime()
        val listened = historyListenedMs
        if (listened >= 10_000 || completed) {
            val event = PlayEventEntity(
                trackUri = uri,
                startedAtMs = historyStartedAtMs,
                listenedMs = listened,
                completed = completed,
                skipped = !completed && listened in 1..29_999,
                source = "local",
            )
            serviceScope.launch {
                // A database that can't open (e.g. a failed migration) must not take playback down.
                runCatching { libraryDao.addPlayEvent(event) }
                    .onFailure { android.util.Log.e("SwipeTune", "Couldn't record a play", it) }
            }
        }
        historyTrackUri = null
        historyStartedAtMs = 0
        historyPlayingSinceMs = 0
        historyListenedMs = 0
    }

    private val sleepTimer = Runnable {
        mediaSession?.player?.pause()
        featureStore.save(featureStore.load().copy(sleepDeadlineMs = 0))
    }

    private val playbackFade = object : Runnable {
        override fun run() {
            val player = mediaSession?.player ?: return
            val seconds = fadeSeconds
            val remaining = player.duration - player.currentPosition
            val windowMs = seconds * 1000L
            player.volume = if (seconds > 0 && remaining in 1..windowMs) {
                replayGainVolume * (remaining.toFloat() / windowMs).coerceIn(0f, 1f)
            } else replayGainVolume
            if (player.isPlaying) handler.postDelayed(this, 100)
        }
    }

    private fun applyOffloadPreferences(player: ExoPlayer, preferences: PlaybackPreferences) {
        val mode = if (preferences.offloadEnabled) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        val offload = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(mode)
            .setIsGaplessSupportRequired(preferences.gaplessEnabled)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(offload)
            .build()
    }

    companion object {
        const val ACTION_REFRESH_FEATURES = "dev.swipetune.app.REFRESH_PLAYBACK_FEATURES"
        const val ACTION_PLAY_PAUSE = "dev.swipetune.app.PLAY_PAUSE"
        const val ACTION_NEXT = "dev.swipetune.app.NEXT"
        const val ACTION_PREVIOUS = "dev.swipetune.app.PREVIOUS"
        const val ROOT = "root"
        private const val MAX_CONSECUTIVE_SKIPS = 5
        const val SONGS = "songs"
        const val ALBUMS = "albums"
        const val ARTISTS = "artists"
        const val GENRES = "genres"
        const val FOLDERS = "folders"
    }
}

/** ReplayGain track gain in dB from ID3 TXXX, Vorbis comment or MP4 freeform tags; null when untagged. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal fun replayGainTrackDb(metadata: Metadata?): Float? {
    metadata ?: return null
    return (0 until metadata.length()).firstNotNullOfOrNull { index ->
        when (val entry = metadata[index]) {
            is TextInformationFrame -> if (entry.description.equals(TRACK_GAIN, true)) entry.values.firstOrNull()?.parseGainDb() else null
            is VorbisComment -> if (entry.key.equals(TRACK_GAIN, true)) entry.value.parseGainDb() else null
            // M4A/AAC files carry ReplayGain in iTunes freeform atoms (----:com.apple.iTunes:replaygain_track_gain).
            is InternalFrame -> if (entry.description.equals(TRACK_GAIN, true)) entry.text.parseGainDb() else null
            else -> null
        }
    }
}

/** Never amplifies: positive gains would clip without a limiter. */
internal fun replayGainFactor(gainDb: Float?): Float = gainDb?.let { min(1f, 10f.pow(it / 20f)) } ?: 1f

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal fun Tracks.selectedAudioMetadata(): Metadata? = groups
    .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
    ?.let { group -> (0 until group.length).firstOrNull(group::isTrackSelected)?.let { group.getTrackFormat(it).metadata } }

private const val TRACK_GAIN = "REPLAYGAIN_TRACK_GAIN"

private fun String.parseGainDb(): Float? = Regex("[-+]?\\d+(?:\\.\\d+)?").find(this)?.value?.toFloatOrNull()
