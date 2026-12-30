package dev.swipetune.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlinx.coroutines.launch

private enum class PlayerPane { NOW_PLAYING, LYRICS, QUEUE }

@Composable
private fun SwipeablePlayerArtwork(
    state: AppUiState,
    viewModel: MusicViewModel,
    modifier: Modifier,
    shape: RoundedCornerShape,
) {
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val displayedOffset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = if (dragging || !state.expressiveMotion) tween(0) else spring(stiffness = 520f),
        label = "player artwork swipe",
    )
    BoxWithConstraints(modifier) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val threshold = widthPx * .18f
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(state.nowPlayingUri, widthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragCancel = {
                            dragging = false
                            dragOffset = 0f
                        },
                        onDragEnd = {
                            val releaseOffset = dragOffset
                            dragging = false
                            if (abs(releaseOffset) >= threshold) {
                                if (releaseOffset < 0) viewModel.nextVisibleSong() else viewModel.skipToPreviousTrack()
                            }
                            dragOffset = 0f
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragOffset = (dragOffset + amount).coerceIn(-widthPx, widthPx)
                        },
                    )
                },
        ) {
            ExpressiveArtwork(
                state,
                Modifier
                    .fillMaxSize()
                    .playerCover(true)
                    .graphicsLayer {
                        if (state.expressiveMotion) {
                            translationX = displayedOffset
                            rotationZ = (displayedOffset / widthPx) * 2.5f
                            alpha = 1f - (abs(displayedOffset) / widthPx) * .28f
                        }
                },
                shape,
            )
            val cueAlpha = (abs(displayedOffset) / threshold).coerceIn(0f, 1f)
            if (cueAlpha > 0f) {
                Surface(
                    modifier = Modifier
                        .align(if (displayedOffset < 0) Alignment.CenterEnd else Alignment.CenterStart)
                        .padding(16.dp)
                        .alpha(cueAlpha),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = .86f),
                ) {
                    Icon(
                        if (displayedOffset < 0) Icons.Default.SkipNext else Icons.Default.SkipPrevious,
                        if (displayedOffset < 0) "Release for next song" else "Release for previous song",
                        Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimedLyrics(state: AppUiState, viewModel: MusicViewModel, modifier: Modifier) {
    val position = viewModel.positionMs.collectAsStateWithLifecycle()
    val active by remember(state.lyrics) { derivedStateOf {
            state.lyrics.indexOfLast { line -> line.timestampMs?.let { it <= position.value } == true }
        } }
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var follow by remember(state.nowPlayingUri) { mutableStateOf(true) }
    LaunchedEffect(dragging) { if (dragging) follow = false }
    LaunchedEffect(active, follow, state.nowPlayingUri) {
        if (follow && active >= 0) {
            val target = (active - 1).coerceAtLeast(0)
            if (state.expressiveMotion) list.animateScrollToItem(target) else list.scrollToItem(target)
        }
    }
    Box(modifier) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 44.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(state.lyrics) { index, line ->
            val color by animateColorAsState(if (index == active) playerLight().accent
                    else MaterialTheme.colorScheme.onSurfaceVariant, tween(140), label = "lyric")
                Text(line.text, style = MaterialTheme.typography.titleLarge, color = color,
                    fontWeight = if (index == active) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth().clickable(enabled = line.timestampMs != null) {
                        line.timestampMs?.let(viewModel::seekTo)
                        follow = true
                    }.padding(vertical = 10.dp))
            }
        }
        if (!follow && active >= 0) Button(onClick = { follow = true }, modifier = Modifier.align(Alignment.BottomCenter)) {
            Text("Follow lyrics")
        }
    }
}

@Composable
private fun PlaybackControls(state: AppUiState, viewModel: MusicViewModel, compact: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tight = compact || maxWidth < 310.dp
        val skipSize = if (tight) 48.dp else 56.dp
        val skipColors = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerOption(state.shuffleEnabled, viewModel::toggleShuffle) {
                Icon(Icons.Default.Shuffle, if (state.shuffleEnabled) "Disable shuffle" else "Enable shuffle")
            }
            IconButton(onClick = viewModel::previousVisibleSong, modifier = Modifier.size(skipSize), colors = skipColors) {
                Icon(Icons.Default.SkipPrevious, "Previous song", Modifier.size(32.dp))
            }
            MorphingPlayButton(state.isPlaying, viewModel::togglePlayPause,
                Modifier.size(width = if (tight) 66.dp else 94.dp, height = if (tight) 56.dp else 72.dp))
            IconButton(onClick = viewModel::nextVisibleSong, modifier = Modifier.size(skipSize), colors = skipColors) {
                Icon(Icons.Default.SkipNext, "Next song", Modifier.size(32.dp))
            }
            PlayerOption(state.repeatMode != RepeatMode.OFF, viewModel::cycleRepeatMode) {
                Icon(if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    "Repeat ${state.repeatMode.name.lowercase()}")
            }
        }
    }
}

@Composable
private fun PaneTransport(state: AppUiState, viewModel: MusicViewModel, short: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (short) 0.dp else 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = viewModel::previousVisibleSong) { Icon(Icons.Default.SkipPrevious, "Previous song") }
        MorphingPlayButton(state.isPlaying, viewModel::togglePlayPause,
            if (short) Modifier.size(48.dp) else Modifier.size(82.dp, 60.dp))
        IconButton(onClick = viewModel::nextVisibleSong) { Icon(Icons.Default.SkipNext, "Next song") }
    }
}

@Composable
internal fun FullPlayerOverlay(
    state: AppUiState,
    viewModel: MusicViewModel,
    onDismiss: () -> Unit,
) {
    var paneState by rememberSaveable { mutableStateOf(PlayerPane.NOW_PLAYING) }
    var showSaveQueue by remember { mutableStateOf(false) }
    val short = windowSize().height < 480.dp
    val showQueue = paneState == PlayerPane.QUEUE
    val showLyrics = paneState == PlayerPane.LYRICS
    var showPlayerMenu by remember { mutableStateOf(false) }
    var relatedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var relatedAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerSong by remember { mutableStateOf<SongRef?>(null) }
    var deleteSong by remember { mutableStateOf<SongRef?>(null) }
    val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importLyrics)
    }
    val back: () -> Unit = { if (paneState == PlayerPane.NOW_PLAYING) onDismiss() else paneState = PlayerPane.NOW_PLAYING }
    BackHandler(onBack = back)
    val light = playerLight()
    val actionColors = ButtonDefaults.buttonColors(containerColor = light.accent, contentColor = light.ink)
    Surface(
        modifier = Modifier.fillMaxSize().verticalPlayerGesture(
            up = false, enabled = paneState == PlayerPane.NOW_PLAYING, onCommit = onDismiss,
        ),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize()) {
            AmbientBackground(immersive = true, enabled = state.artworkAtmosphere)
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = back) {
                        if (showQueue || showLyrics) Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to player")
                        else Icon(Icons.Default.ExpandMore, "Close player")
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when {
                                showQueue -> "Queue"
                                showLyrics -> "Lyrics"
                                else -> "Now playing"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    val album = state.metadata?.album.orEmpty().trim()
                    if (showQueue || showLyrics || (album.isNotEmpty() && !album.equals(state.metadata?.title?.trim(), true))) {
                        Text(
                            when {
                                showQueue -> if (state.queueIndex in state.playbackQueue.indices) "${state.queueIndex + 1} of ${state.playbackQueue.size}" else songCount(state.playbackQueue.size)
                                showLyrics -> state.metadata?.title.orEmpty()
                                else -> album
                            },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (short && paneState == PlayerPane.NOW_PLAYING) {
                        IconButton(onClick = { paneState = PlayerPane.LYRICS }) { Icon(Icons.Default.Lyrics, "Lyrics") }
                        IconButton(onClick = { paneState = PlayerPane.QUEUE }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
                    }
                    state.nowPlayingSong?.let { song ->
                        Box {
                            IconButton(onClick = { showPlayerMenu = true }) {
                                Icon(Icons.Default.MoreVert, "More playback options")
                            }
                            DropdownMenu(expanded = showPlayerMenu, onDismissRequest = { showPlayerMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Add to playlist") },
                                    onClick = {
                                        showPlayerMenu = false
                                        pickerSong = song
                                    },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                                )
                                DropdownMenuItem(text = { Text("Song details") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ManageSearch, null) },
                                    onClick = { showPlayerMenu = false; viewModel.improvements.details(song) })
                                if (song.album.isNotBlank() && !song.album.equals("Unknown album", true)) {
                                    DropdownMenuItem(text = { Text("View album") }, leadingIcon = { Icon(Icons.Default.Album, null) },
                                        onClick = { showPlayerMenu = false; relatedAlbum = song.albumGroupKey })
                                }
                                if (song.artist.isNotBlank() && !song.artist.equals("Unknown artist", true)) {
                                    DropdownMenuItem(text = { Text("More by this artist") }, leadingIcon = { Icon(Icons.Default.Person, null) },
                                        onClick = { showPlayerMenu = false; relatedArtist = song.artist })
                                }
                                HorizontalDivider()
                                val reviewDecision = state.decisions[song.uri]
                                if (reviewDecision != ReviewDecision.KEPT) {
                                    DropdownMenuItem(
                                        text = { Text("Mark accepted") },
                                        onClick = {
                                            showPlayerMenu = false
                                            viewModel.setReviewDecision(song, ReviewDecision.KEPT)
                                        },
                                        leadingIcon = { Icon(Icons.Default.Check, null) },
                                    )
                                }
                                if (reviewDecision != ReviewDecision.REJECTED) {
                                    DropdownMenuItem(
                                        text = { Text("Mark rejected") },
                                        onClick = {
                                            showPlayerMenu = false
                                            viewModel.setReviewDecision(song, ReviewDecision.REJECTED)
                                        },
                                        leadingIcon = { Icon(Icons.Default.Close, null) },
                                    )
                                }
                                if (reviewDecision != null) {
                                    DropdownMenuItem(
                                        text = { Text("Clear Review decision") },
                                        onClick = {
                                            showPlayerMenu = false
                                            viewModel.setReviewDecision(song, null)
                                        },
                                        leadingIcon = { Icon(Icons.Default.Restore, null) },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Delete from device") },
                                    onClick = {
                                        showPlayerMenu = false
                                        deleteSong = song
                                    },
                                    leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                                )
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = paneState,
                    modifier = Modifier.weight(1f),
                    transitionSpec = {
                        val direction = if (targetState == PlayerPane.NOW_PLAYING) -1 else 1
                        if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                        else (fadeIn(tween(180)) + slideInHorizontally(tween(280)) { direction * it / 7 }) togetherWith
                            (fadeOut(tween(130)) + slideOutHorizontally(tween(220)) { -direction * it / 9 })
                    },
                    label = "player pane",
                ) { pane ->
                    Column(Modifier.fillMaxSize()) {
                        if (pane == PlayerPane.QUEUE) {
                            val queue = remember(state.playbackQueue, state.songs) {
                                val songsByUri = state.songsByUri
                                state.playbackQueue.mapIndexedNotNull { index, uri -> songsByUri[uri]?.let { index to it } }
                            }
                            if (queue.isEmpty()) {
                                Column(
                                    Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(56.dp), tint = light.accent)
                                    Spacer(Modifier.height(16.dp))
                                    Text("The queue is empty", style = MaterialTheme.typography.headlineSmall)
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = if (short) 0.dp else 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    IconButton(onClick = viewModel::undoQueueEdit, enabled = state.canUndoQueue) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo edit") }
                                    TextButton(onClick = viewModel::clearUpcomingQueue, enabled = state.queueIndex < state.playbackQueue.lastIndex,
                                        colors = ButtonDefaults.textButtonColors(contentColor = light.accent),
                                        modifier = Modifier.weight(1.6f)) { Text("Clear upcoming") }
                                    Button(onClick = { showSaveQueue = true }, colors = actionColors,
                                        contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Save", maxLines = 1) }
                                }
                                val queueState = rememberLazyListState(initialFirstVisibleItemIndex = (state.queueIndex - 1).coerceAtLeast(0))
                                LazyColumn(
                                    state = queueState,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    items(queue, key = { (index, song) -> "$index:${song.uri}" }) { (index, song) ->
                                        val active = index == state.queueIndex
                                        Row(
                                            Modifier
                                                .then(if (state.expressiveMotion) Modifier.animateItem(fadeInSpec = tween(140),
                                                    fadeOutSpec = tween(120), placementSpec = tween(180)) else Modifier)
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(if (active) 24.dp else 16.dp))
                                                .background(
                                                    if (active) light.accent.copy(alpha = .14f)
                                                else Color.Transparent,
                                            )
                                                .clickable { viewModel.playQueueItem(index) }
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            LibraryArtwork(song, viewModel, Modifier.size(52.dp), RoundedCornerShape(15.dp))
                                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                                                    color = if (active) light.accent else MaterialTheme.colorScheme.onSurface)
                                                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (active) PlayingBars(state.isPlaying, state.expressiveMotion)
                                            TrackActions(song, index, state.playbackQueue.lastIndex,
                                                onMove = { viewModel.moveQueueItem(index, it) },
                                                onRemove = { viewModel.removeQueueItem(index) }, destination = "queue",
                                                onCopy = { pickerSong = song })
                                        }
                                    }
                                }
                                PaneTransport(state, viewModel, short)
                            }
                        } else if (pane == PlayerPane.LYRICS) {
                            if (state.lyrics.isEmpty()) {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(if (short) 4.dp else 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.Default.Lyrics, null, Modifier.size(56.dp), tint = light.accent)
                                    Spacer(Modifier.height(16.dp))
                                    Text("No lyrics yet", style = MaterialTheme.typography.headlineSmall)
                                    Text("Import a text file or synced .lrc lyrics for this song.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Button(onClick = { lyricsPicker.launch(arrayOf("text/plain", "application/octet-stream")) },
                                        colors = actionColors, modifier = Modifier.padding(top = 18.dp)) {
                                        Text("Import lyrics")
                                    }
                                }
                            } else {
                                TimedLyrics(state, viewModel, Modifier.weight(1f).fillMaxWidth())
                            }
                            ExpressiveSeekBar(state, viewModel, showTime = !short)
                            PaneTransport(state, viewModel, short)
                        } else {
                            if (short) {
                                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                        SwipeablePlayerArtwork(state, viewModel, Modifier.size(minOf(maxHeight, maxWidth)), RoundedCornerShape(24.dp))
                                    }
                                    Column(Modifier.weight(1.6f).padding(start = 16.dp).verticalScroll(rememberScrollState())) {
                                        Text(state.metadata?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(state.metadata?.artist.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        ExpressiveSeekBar(state, viewModel, showTime = true)
                                        PlaybackControls(state, viewModel, compact = true)
                                    }
                                }
                            } else {
                                Column(Modifier.weight(1f).fillMaxWidth()) {
                                    BoxWithConstraints(
                                        Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SwipeablePlayerArtwork(
                                            state,
                                            viewModel,
                                            Modifier.size(minOf(maxWidth, maxHeight)),
                                            RoundedCornerShape(32.dp),
                                        )
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                state.metadata?.title ?: state.nowPlayingSong?.title.orEmpty(),
                                                style = if (windowSize().height < 690.dp) MaterialTheme.typography.titleLarge
                                                    else MaterialTheme.typography.headlineMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val artist = state.nowPlayingSong?.artist.orEmpty()
                                            val canExplore = artist.isNotBlank() && !artist.equals("Unknown artist", true)
                                            Row(Modifier.clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = canExplore, onClickLabel = "More by this artist") { relatedArtist = artist }
                                                .heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(state.metadata?.artist ?: artist, modifier = Modifier.weight(1f, fill = false),
                                                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (canExplore) Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = light.accent)
                                            }
                                        }
                                        state.nowPlayingSong?.let { song ->
                                            PlayerOption(state.isFavorite(song), { viewModel.toggleFavorite(song) }) {
                                                Icon(
                                                    if (state.isFavorite(song)) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                    if (state.isFavorite(song)) "Remove from favorites" else "Add to favorites",
                                                )
                                            }
                                        }
                                    }
                                }

                                ExpressiveSeekBar(state, viewModel, showTime = true)
                                PlaybackControls(state, viewModel, compact = windowSize().width <= 340.dp || windowSize().height < 680.dp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val paneColors = ButtonDefaults.textButtonColors(
                                        containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .065f),
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    )
                                    TextButton(onClick = { paneState = PlayerPane.LYRICS }, modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(26.dp, 10.dp, 10.dp, 26.dp), colors = paneColors) {
                                        Icon(Icons.Default.Lyrics, null, Modifier.size(20.dp))
                                        Text("Lyrics", Modifier.padding(start = 8.dp))
                                    }
                                    TextButton(onClick = { paneState = PlayerPane.QUEUE }, modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp, 26.dp, 26.dp, 10.dp), colors = paneColors) {
                                        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(20.dp))
                                        Text("Queue", Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    relatedArtist?.let { RelatedMusicSheet(it, false, state, viewModel) { relatedArtist = null } }
    relatedAlbum?.let { RelatedMusicSheet(it, true, state, viewModel) { relatedAlbum = null } }
    if (showSaveQueue) {
        var name by remember { mutableStateOf("") }
        val duplicate = state.playlists.any { it.name.equals(name.trim(), true) }
        AlertDialog(
            onDismissRequest = { showSaveQueue = false },
            title = { Text("Save queue") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Playlist name") }, singleLine = true,
                    isError = duplicate, supportingText = if (duplicate) ({ Text("You already have a playlist with this name.") }) else null)
            },
            confirmButton = {
                Button(onClick = { viewModel.saveQueueAsPlaylist(name); showSaveQueue = false }, enabled = name.isNotBlank() && !duplicate) {
                    Text("Save playlist")
                }
            },
            dismissButton = { TextButton(onClick = { showSaveQueue = false }) { Text("Cancel") } },
        )
    }
    val currentSong = deleteSong
    pickerSong?.let { picked ->
        PlaylistPicker(state, listOf(picked.uri), viewModel, { pickerSong = null })
    }
    if (currentSong != null) {
        AlertDialog(
            onDismissRequest = { deleteSong = null },
            icon = { Icon(Icons.Default.DeleteOutline, null) },
            title = { Text("Delete this song?") },
            text = { Text("${currentSong.title} will be permanently removed from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteSong = null
                        viewModel.requestDeleteSong(currentSong)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteSong = null }) { Text("Cancel") } },
        )
    }
}
