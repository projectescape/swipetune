package dev.swipetune.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimationRepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ExpressiveScreen { LIBRARY, REVIEW_SETUP, REVIEW, REVIEW_DECISIONS, SETTINGS }
private enum class PlayerPane { NOW_PLAYING, LYRICS, QUEUE }

private val ScreenEdge = 16.dp
private val ListItemInset = 8.dp

@Composable
internal fun ExpressiveSwipeTuneApp(viewModel: MusicViewModel, onChooseFolder: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(ExpressiveScreen.LIBRARY) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val screens = rememberSaveableStateHolder()
    var decisionOrigin by rememberSaveable { mutableStateOf(ExpressiveScreen.SETTINGS) }
    var reviewOrigin by rememberSaveable { mutableStateOf(ExpressiveScreen.SETTINGS) }
    LaunchedEffect(state.nowPlayingUri) { if (state.nowPlayingUri == null) showPlayer = false }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage, state.errorMessage) {
        (state.errorMessage ?: state.statusMessage)?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(screen) {
        viewModel.awaitLibrary()
        if (screen == ExpressiveScreen.REVIEW) {
            viewModel.enterReviewMode()
        } else {
            viewModel.exitReviewMode()
        }
    }

    PlayerScene(state, expanded = showPlayer && state.nowPlayingSong != null) {
        Box(Modifier.fillMaxSize()) {
            AmbientBackground(immersive = false, enabled = state.artworkAtmosphere)
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { if (!showPlayer) SnackbarHost(snackbar) },
                bottomBar = {
                    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                        AnimatedVisibility(state.nowPlayingUri != null && screen != ExpressiveScreen.REVIEW) {
                            CompactGlassPlayer(state, viewModel, onOpenPlayer = { showPlayer = true })
                        }
                    }
                },
            ) { padding ->
                if (state.isScanning && state.songs.isEmpty()) {
                    ExpressiveLoading(Modifier.padding(padding))
                } else {
                    AnimatedContent(
                        targetState = screen,
                        modifier = Modifier
                            .padding(padding)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        transitionSpec = {
                            if (state.expressiveMotion) {
                                (fadeIn(tween(260)) + scaleIn(tween(320), initialScale = .985f)) togetherWith
                                    (fadeOut(tween(170)) + scaleOut(tween(170), targetScale = 1.015f))
                            } else {
                                fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                            }
                        },
                        label = "screen",
                    ) { destination ->
                        screens.SaveableStateProvider(destination.name) {
                            when (destination) {
                                ExpressiveScreen.LIBRARY -> ExpressiveLibrary(
                                    state,
                                    viewModel,
                                    onChooseFolder = onChooseFolder,
                                    onOpenSettings = { screen = ExpressiveScreen.SETTINGS },
                                    onOpenReview = { screen = ExpressiveScreen.REVIEW_SETUP },
                                )
                                ExpressiveScreen.REVIEW -> ExpressiveReview(
                                    state,
                                    viewModel,
                                    onClose = { screen = reviewOrigin },
                                    onOpenDecisions = { decisionOrigin = destination; screen = ExpressiveScreen.REVIEW_DECISIONS },
                                )
                                ExpressiveScreen.REVIEW_DECISIONS -> ExpressiveReviewDecisions(state, viewModel, onBack = { screen = decisionOrigin })
                                ExpressiveScreen.REVIEW_SETUP, ExpressiveScreen.SETTINGS -> ExpressiveSettings(
                                    state,
                                    viewModel,
                                    onChooseFolder,
                                    onBack = { screen = ExpressiveScreen.LIBRARY },
                                    reviewOnly = destination == ExpressiveScreen.REVIEW_SETUP,
                                    onStartReview = { scope ->
                                        reviewOrigin = destination
                                        viewModel.prepareReview(scope)
                                        screen = ExpressiveScreen.REVIEW
                                    },
                                    onOpenReviewDecisions = { decisionOrigin = destination; screen = ExpressiveScreen.REVIEW_DECISIONS },
                                )
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = showPlayer && state.nowPlayingSong != null,
                enter = fadeIn(tween(if (state.expressiveMotion) 315 else 100)),
                exit = fadeOut(tween(if (state.expressiveMotion) 335 else 100)),
            ) {
                FullPlayerOverlay(state, viewModel, onDismiss = { showPlayer = false })
            }
            ImproveLibrary(state, viewModel)
            // A dialog, not a snackbar: it must stay until read, and must not block transient messages.
            state.recoveryNotice?.let { notice ->
                AlertDialog(
                    onDismissRequest = viewModel::dismissRecoveryNotice,
                    icon = { Icon(Icons.Default.Warning, null) },
                    title = { Text("Library state was reset") },
                    text = { Text(notice) },
                    confirmButton = { TextButton(onClick = viewModel::dismissRecoveryNotice) { Text("OK") } },
                )
            }
            if (showPlayer) SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 60.dp))
        }
    }
}

@Composable
private fun FrostedSurface(
    modifier: Modifier = Modifier,
    state: AppUiState? = null,
    shape: RoundedCornerShape = RoundedCornerShape(28.dp),
    content: @Composable () -> Unit,
) {
    val tint = playerLight().accent
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = shape,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(
            tint.copy(alpha = .38f), colors.outlineVariant.copy(alpha = .19f),
        ))),
    ) {
        Box {
            if (state?.artworkAtmosphere == true) state.metadata?.artwork?.let { art ->
                Image(
                    bitmap = art.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().graphicsLayer {
                        scaleX = 1.22f
                        scaleY = 1.55f
                        alpha = .15f
                    }.blur(26.dp),
                )
            }
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(
                tint.copy(alpha = .11f), colors.surfaceContainerHigh.copy(alpha = .42f),
            ))))
            content()
        }
    }
}

@Composable
private fun windowSize(): androidx.compose.ui.unit.DpSize {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { androidx.compose.ui.unit.DpSize(size.width.toDp(), size.height.toDp()) }
}

@Composable
private fun ExpressiveLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        FrostedSurface {
            Row(
                Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Column {
                    Text("Reading your library", style = MaterialTheme.typography.titleMedium)
                    Text("Finding audio and artwork…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String, hint: String, modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null, onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    TextField(
        value = value, onValueChange = onChange, singleLine = true,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth(),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .78f),
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (value.isEmpty() && action == null) null else ({
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onChange(""); focus.clearFocus() }) { Icon(Icons.Default.Close, "Clear search") }
                }
                action?.invoke()
            }
        }),
    )
}

@Composable
private fun PlaylistPicker(
    state: AppUiState,
    uris: List<String>,
    viewModel: MusicViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(state.playlists.isEmpty()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val existing = remember(state.playlists, uris) {
        state.playlists.filter { it.songUris.toHashSet().containsAll(uris) }.mapTo(hashSetOf(), UserPlaylist::id)
    }
    val duplicate = state.playlists.any { it.name.equals(name.trim(), true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (creating) {
                    OutlinedTextField(name, { name = it }, label = { Text("New playlist name") },
                        singleLine = true, isError = duplicate, modifier = Modifier.fillMaxWidth())
                    if (duplicate) Text("A playlist already has this name.", color = MaterialTheme.colorScheme.error)
                } else {
                    TextButton(onClick = { creating = true }) {
                        Icon(Icons.Default.Add, null)
                        Text("New playlist", Modifier.padding(start = 8.dp))
                    }
                }
                if (state.playlists.size > 5) SearchField(query, "Find a playlist") { query = it }
                val results = state.playlists.filter { it.name.contains(query.trim(), true) }
                if (results.isEmpty() && query.isNotBlank()) Text("No matching playlists")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(results, key = UserPlaylist::id) { p ->
                        val added = p.id in existing
                        val checked = p.id in chosen
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .toggleable(added || checked, enabled = !added, role = Role.Checkbox) {
                                chosen = if (it) chosen + p.id else chosen - p.id
                            }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(added || checked, null, enabled = !added)
                            Text(p.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (added) Text("Added", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            val total = chosen.size + if (name.isBlank()) 0 else 1
            Button(enabled = total > 0 && !duplicate, onClick = {
                    viewModel.addToPlaylists(chosen, uris, name)
                    onSaved()
                    onDismiss()
            }) { Text(if (total > 1) "Add to $total" else if (name.isNotBlank()) "Create & add" else "Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AddSongsPicker(state: AppUiState, playlist: UserPlaylist, viewModel: MusicViewModel, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val available = remember(state.songs, state.decisions, playlist.songUris) {
        val existing = playlist.songUris.toHashSet()
        state.visibleSongs.filterNot { it.uri in existing }.sortedBy { it.title.lowercase() }
    }
    val results = remember(available, query) { available.filter { it.matches(query.trim()) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to ${playlist.name}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SearchField(query, "Find songs") { query = it }
                if (results.isEmpty()) Text(if (query.isBlank()) "All library songs are already here." else "No matching songs")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(results, key = SongRef::uri) { song ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .toggleable(song.uri in chosen, role = Role.Checkbox) {
                                chosen = if (it) chosen + song.uri else chosen - song.uri
                            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LibraryArtwork(song, viewModel, Modifier.size(44.dp), RoundedCornerShape(12.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(song.uri in chosen, null)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = chosen.isNotEmpty(), onClick = {
                    viewModel.addToPlaylists(setOf(playlist.id), chosen.toList())
                    onDismiss()
            }) { Text(if (chosen.isEmpty()) "Add" else "Add ${chosen.size}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ExpressiveLibrary(
    state: AppUiState,
    viewModel: MusicViewModel,
    onChooseFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReview: () -> Unit,
) {
    var libraryView by rememberSaveable { mutableStateOf(LibraryView.SONGS) }
    var songsQuery by rememberSaveable { mutableStateOf("") }
    var playlistQuery by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.TITLE) }
    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCollection by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    val visibleSongs = remember(state.songs, state.decisions) { state.visibleSongs }
    val pagerState = rememberPagerState(initialPage = libraryView.ordinal) { LibraryView.entries.size }
    val sectionListState = rememberLazyListState()
    // The pager disposes off-screen pages. Keep each scroll anchor above both detail transitions.
    val lists = LibraryView.entries.associateWith { rememberLazyListState() }
    val albumGrid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val short = windowSize().height < 480.dp
    val detailStates = rememberSaveableStateHolder()
    var sorting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val selecting = state.selectedSongUris.isNotEmpty()
    val inDetail = selectedCollection != null || selectedPlaylistId != null
    val playlistTab = libraryView == LibraryView.PLAYLISTS
    var showSections by remember { mutableStateOf(false) }
    val query = if (playlistTab) playlistQuery else songsQuery
    val changeQuery: (String) -> Unit = { if (playlistTab) playlistQuery = it else songsQuery = it }
    val order = remember(visibleSongs, sort, state.albumSort) { LibraryOrder(visibleSongs, sort, state.albumSort) }
    val currentSongs = rememberLibrarySongs(order, state, query, libraryView)
    BackHandler(enabled = selecting || inDetail || query.isNotEmpty()) {
        when {
            selecting -> viewModel.clearSongSelection()
            inDetail -> { selectedCollection = null; selectedPlaylistId = null }
            else -> { changeQuery(""); focus.clearFocus() }
        }
    }
    LaunchedEffect(pagerState.settledPage) {
        val next = LibraryView.entries[pagerState.settledPage]
        if (next != libraryView) {
            libraryView = next
            focus.clearFocus()
        }
    }
    LaunchedEffect(libraryView, short) {
        if (short) return@LaunchedEffect
        val layout = sectionListState.layoutInfo
        val chip = layout.visibleItemsInfo.find { it.index == libraryView.ordinal }
        if (chip == null || chip.offset < 0 || chip.offset + chip.size > layout.viewportEndOffset - layout.afterContentPadding) {
            val target = (libraryView.ordinal - 1).coerceAtLeast(0)
            if (state.expressiveMotion) sectionListState.animateScrollToItem(target) else sectionListState.scrollToItem(target)
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        AnimatedVisibility(!inDetail && !selecting,
            enter = if (state.expressiveMotion) expandVertically(tween(210)) + fadeIn(tween(150)) else fadeIn(tween(100)),
            exit = if (state.expressiveMotion) shrinkVertically(tween(180)) + fadeOut(tween(100)) else fadeOut(tween(100))) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = if (short) 0.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (short) {
                        Box {
                            TextButton(onClick = { showSections = true }) {
                                Text(libraryView.label)
                                Icon(Icons.Default.ExpandMore, "Library sections")
                            }
                            DropdownMenu(showSections, { showSections = false }) {
                                LibraryView.entries.forEach { option ->
                                    DropdownMenuItem(text = { Text(option.label) }, onClick = {
                                            showSections = false
                                            scope.launch { pagerState.scrollToPage(option.ordinal) }
                                    })
                                }
                            }
                        }
                        SearchField(query, if (playlistTab) "Search playlists" else "Search",
                            Modifier.weight(1f).padding(horizontal = 8.dp), onChange = changeQuery)
                    }
                    else Column(Modifier.weight(1f)) {
                        Text("Your library", style = if (windowSize().width >= 375.dp) MaterialTheme.typography.headlineLarge
                            else MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val favorites = remember(visibleSongs, state.favorites) { visibleSongs.count { it.uri in state.favorites } }
                        val suffix = when (favorites) { 0 -> ""; 1 -> " · 1 favorite"; else -> " · $favorites favorites" }
                        Text(songCount(visibleSongs.size) + suffix, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!playlistTab) {
                        FilledIconButton(
                            enabled = currentSongs.isNotEmpty(), onClick = { viewModel.playCollection(currentSongs.shuffled()) },
                            modifier = Modifier.size(52.dp), shape = RoundedCornerShape(18.dp),
                        ) { Icon(Icons.Default.Shuffle, "Shuffle ${libraryView.label.lowercase()}") }
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Settings") }
                }
                if (!short) {
                    val canSort = libraryView == LibraryView.SONGS || libraryView == LibraryView.FAVORITES
                    SearchField(
                        query, if (playlistTab) "Search playlists" else "Search your music",
                        Modifier.padding(horizontal = ScreenEdge),
                        action = if (!canSort) null else ({
                            Box(Modifier.padding(end = 4.dp)) {
                                IconButton(onClick = { sorting = true }) { Icon(Icons.Default.SortByAlpha, "Sort by ${sort.label}") }
                                DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                    LibrarySort.entries.forEach { option ->
                                        DropdownMenuItem(text = { Text(option.label) }, onClick = { sort = option; sorting = false },
                                            trailingIcon = { if (sort == option) Icon(Icons.Default.Check, "Selected") })
                                    }
                                }
                            }
                        }), onChange = changeQuery,
                    )
                }
                if (!short) LazyRow(state = sectionListState, contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(LibraryView.entries) { item ->
                        val active = pagerState.currentPage == item.ordinal
                        val tint by animateColorAsState(if (active) MaterialTheme.colorScheme.primary
                            else Color.Transparent, tween(160), label = "section")
                        Surface(
                            modifier = Modifier.semantics { selected = active },
                            onClick = {
                                focus.clearFocus()
                                scope.launch {
                                    if (state.expressiveMotion) pagerState.animateScrollToPage(item.ordinal)
                                    else pagerState.scrollToPage(item.ordinal)
                                }
                            },
                            shape = RoundedCornerShape(20.dp), color = tint,
                            contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(item.label, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (selecting) {
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenEdge), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::clearSongSelection) { Icon(Icons.Default.Close, "Clear selection") }
                Text("${state.selectedSongUris.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { adding = true }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to playlist") }
                IconButton(onClick = viewModel::favoriteSelected) { Icon(Icons.Default.FavoriteBorder, "Favorite selected") }
                var more by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More selection actions") }
                    DropdownMenu(more, { more = false }) {
                        DropdownMenuItem(text = { Text("Play next") }, onClick = viewModel::playSelectedNext)
                        DropdownMenuItem(text = { Text("Add to queue") }, onClick = viewModel::appendSelected)
                        DropdownMenuItem(text = { Text("Mark rejected") }, onClick = viewModel::rejectSelected)
                    }
                }
            }
            if (adding) PlaylistPicker(state, state.selectedSongUris.toList(), viewModel, { adding = false }, viewModel::clearSongSelection)
        }
        val collectionGroups = rememberGroups(currentSongs, libraryView)
        val activeCollection = selectedCollection?.takeIf(collectionGroups::containsKey)
        LaunchedEffect(activeCollection, selectedCollection) {
            if (selectedCollection != null && activeCollection == null) selectedCollection = null
        }
        AnimatedContent(
            targetState = activeCollection,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                else if (targetState != null) {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(280)) { it / 5 }) togetherWith
                        (fadeOut(tween(130)) + slideOutHorizontally(tween(220)) { -it / 8 })
                } else {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(280)) { -it / 5 }) togetherWith
                        (fadeOut(tween(130)) + slideOutHorizontally(tween(220)) { it / 8 })
                }
            },
            label = "library detail",
        ) { collectionName ->
            detailStates.SaveableStateProvider(collectionName?.let { "${libraryView.name}:$it" } ?: "library:pages") {
                val selectedSongs = collectionName?.let(collectionGroups::get)
                if (collectionName != null && selectedSongs != null) {
                    CollectionDetail(
                        name = if (libraryView == LibraryView.ALBUMS) selectedSongs.first().album else collectionName,
                        songs = selectedSongs,
                        isAlbum = libraryView == LibraryView.ALBUMS,
                        state = state,
                        viewModel = viewModel,
                        onBack = { selectedCollection = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = !inDetail && !selecting,
                        key = { LibraryView.entries[it].name },
                    ) { page ->
                        val pageView = LibraryView.entries[page]
                        val pageSongs = if (pageView == libraryView) currentSongs else
                            rememberLibrarySongs(order, state, songsQuery, pageView)
                        LibraryPage(
                            view = pageView,
                            listState = lists.getValue(pageView),
                            albumGrid = albumGrid,
                            songs = pageSongs,
                            groups = if (pageView == libraryView) collectionGroups else rememberGroups(pageSongs, pageView),
                            query = if (pageView == LibraryView.PLAYLISTS) playlistQuery else songsQuery,
                            onChooseFolder = onChooseFolder,
                            onOpenReview = onOpenReview,
                            browseSongs = {
                                changeQuery("")
                                scope.launch {
                                    if (state.expressiveMotion) pagerState.animateScrollToPage(LibraryView.SONGS.ordinal)
                                    else pagerState.scrollToPage(LibraryView.SONGS.ordinal)
                                }
                            },
                            openRejected = {
                                scope.launch {
                                    pagerState.scrollToPage(LibraryView.PLAYLISTS.ordinal)
                                    libraryView = LibraryView.PLAYLISTS
                                    selectedPlaylistId = REJECTED_PLAYLIST_ID
                                }
                            },
                            state = state,
                            viewModel = viewModel,
                            selectedPlaylistId = selectedPlaylistId,
                            onSelectedPlaylist = { selectedPlaylistId = it },
                            onCreatePlaylist = { showCreatePlaylist = true },
                            onOpenCollection = { selectedCollection = it },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

    }

    if (showCreatePlaylist) {
        var name by remember { mutableStateOf("") }
        val duplicate = state.playlists.any { it.name.equals(name.trim(), ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            icon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Playlist name") },
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("You already have a playlist with this name.") }) else null,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedPlaylistId = viewModel.createPlaylist(name)
                        playlistQuery = ""
                        showCreatePlaylist = false
                    },
                    enabled = name.isNotBlank() && !duplicate,
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreatePlaylist = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun rememberLibrarySongs(
    order: LibraryOrder, state: AppUiState, query: String, view: LibraryView,
): List<SongRef> {
    val favorites = if (view == LibraryView.FAVORITES) state.favorites else emptySet()
    val history = if (view == LibraryView.HISTORY) state.recentHistory else emptyList()
    // Filtering a sorted list preserves its ordering while the user types.
    val ordered = remember(order, favorites, history, view) { order.songs(view, favorites, history) }
    return remember(ordered, query) {
        val term = query.trim()
        if (term.isEmpty()) ordered else ordered.filter { it.matches(term) }
    }
}

@Composable
private fun rememberGroups(songs: List<SongRef>, view: LibraryView) = remember(songs, view) {
    when (view) {
        LibraryView.ALBUMS -> songs.groupBy { it.albumGroupKey }
        LibraryView.ARTISTS -> songs.groupBy(SongRef::artist)
        LibraryView.GENRES -> songs.groupBy(SongRef::genre)
        LibraryView.FOLDERS -> songs.groupBy { it.folderKey }
        else -> emptyMap()
    }
}

@Composable
private fun LibraryPage(
    view: LibraryView,
    listState: LazyListState,
    albumGrid: LazyGridState,
    songs: List<SongRef>,
    groups: Map<String, List<SongRef>>,
    query: String,
    state: AppUiState,
    viewModel: MusicViewModel,
    selectedPlaylistId: String?,
    onChooseFolder: () -> Unit,
    onOpenReview: () -> Unit,
    browseSongs: () -> Unit,
    openRejected: () -> Unit,
    onSelectedPlaylist: (String?) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (view == LibraryView.PLAYLISTS) {
        val playlistStates = rememberSaveableStateHolder()
        AnimatedContent(
            targetState = selectedPlaylistId,
            modifier = modifier,
            transitionSpec = {
                if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                else if (targetState != null) {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(280)) { it / 5 }) togetherWith
                        (fadeOut(tween(130)) + slideOutHorizontally(tween(220)) { -it / 8 })
                } else {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(280)) { -it / 5 }) togetherWith
                        (fadeOut(tween(130)) + slideOutHorizontally(tween(220)) { it / 8 })
                }
            },
            label = "playlist detail",
        ) { playlistId ->
            playlistStates.SaveableStateProvider(playlistId ?: "playlists") {
                ExpressivePlaylists(
                    listState = listState,
                    query = query,
                    state = state,
                    viewModel = viewModel,
                    selectedPlaylistId = playlistId,
                    onSelectedPlaylist = onSelectedPlaylist,
                    onCreate = onCreatePlaylist,
                    onOpenReview = onOpenReview,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        return
    }
    if (state.songs.isEmpty() || state.songs.all { state.decisions[it.uri] == ReviewDecision.REJECTED }) {
        EmptyLibrary(state, viewModel, onChooseFolder, openRejected, modifier)
        return
    }
    if (songs.isEmpty()) {
        EmptyLibraryResult(query, view, modifier, browseSongs)
        return
    }

    when (view) {
        LibraryView.SONGS, LibraryView.FAVORITES, LibraryView.HISTORY -> {
            Box(modifier) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(end = 8.dp),
                    state = listState,
                    contentPadding = PaddingValues(start = ScreenEdge, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(songs, key = SongRef::uri) { song ->
                        Box(Modifier.animateItem(fadeInSpec = tween(150), fadeOutSpec = tween(120), placementSpec = tween(190))) {
                            ExpressiveSongRow(song, state, viewModel) { viewModel.playCollection(songs, song) }
                        }
                    }
                }
                ExpressiveVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
            }
        }
        LibraryView.ALBUMS -> AlbumGrid(
            gridState = albumGrid,
            groups = groups,
            viewModel = viewModel,
            modifier = modifier,
            onOpen = onOpenCollection,
        )
        LibraryView.ARTISTS -> LibraryCollections(
            listState = listState,
            groups = groups,
            viewModel = viewModel,
            modifier = modifier,
            icon = Icons.Default.Person,
            onOpen = onOpenCollection,
        )
        LibraryView.GENRES -> LibraryCollections(
            listState = listState,
            groups = groups,
            viewModel = viewModel,
            modifier = modifier,
            icon = Icons.Default.GraphicEq,
            onOpen = onOpenCollection,
        )
        LibraryView.FOLDERS -> LibraryCollections(
            listState = listState,
            groups = groups,
            viewModel = viewModel,
            modifier = modifier,
            icon = Icons.Default.Folder,
            onOpen = onOpenCollection,
        )
        LibraryView.PLAYLISTS -> Unit
    }
}

@Composable
private fun ExpressivePlaylists(
    listState: LazyListState,
    query: String,
    state: AppUiState,
    viewModel: MusicViewModel,
    selectedPlaylistId: String?,
    onSelectedPlaylist: (String?) -> Unit,
    onCreate: () -> Unit,
    onOpenReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val importM3u = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importPlaylist) }
    val exportM3u = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        val id = selectedPlaylistId
        if (uri != null && id != null) viewModel.exportPlaylist(id, uri)
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = selectedPlaylistId
        if (uri != null && id != null) viewModel.setPlaylistCover(id, uri)
    }
    val smartSelection = when (selectedPlaylistId) {
        ACCEPTED_PLAYLIST_ID -> "Accepted" to state.acceptedSongs
        REJECTED_PLAYLIST_ID -> "Rejected" to state.rejectedSongs
        else -> null
    }
    val selected = state.playlists.firstOrNull { it.id == selectedPlaylistId }
    val byUri = remember(state.songs, state.decisions) { state.visibleSongs.associateBy(SongRef::uri) }
    val results = remember(query, state.playlists) { state.playlists.filter { it.name.contains(query.trim(), true) } }
    val showAccepted = "Accepted".contains(query.trim(), true)
    val showRejected = "Rejected".contains(query.trim(), true)
    if (selected == null && smartSelection == null) {
        val context = LocalContext.current
        Column(modifier) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onCreate, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Add, null)
                            Text("New playlist", Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { importM3u.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "text/plain")) }) {
                            Icon(Icons.Default.FileOpen, "Import M3U playlist", Modifier.size(20.dp))
                            Text("Import", Modifier.padding(start = 6.dp))
                        }
                    }
                }
                if (!showAccepted && !showRejected && results.isEmpty()) item { EmptyLibraryResult(query, LibraryView.PLAYLISTS) }
                if (showAccepted || showRejected) item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (showAccepted) DecisionPlaylist(
                            accepted = true, songs = state.acceptedSongs, state = state, viewModel = viewModel,
                            onOpen = { onSelectedPlaylist(ACCEPTED_PLAYLIST_ID) }, modifier = Modifier.weight(1f),
                        )
                        if (showRejected) DecisionPlaylist(
                            accepted = false, songs = state.rejectedSongs, state = state, viewModel = viewModel,
                            onOpen = { onSelectedPlaylist(REJECTED_PLAYLIST_ID) }, modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (query.isBlank()) item {
                    SettingsLink(Icons.Default.MusicNote, "Spotify", "Match Accepted songs or sort Spotify playlists") {
                        context.startActivity(Intent(context, SpotifyActivity::class.java))
                    }
                }
                if (results.isNotEmpty()) {
                    item {
                        Text(
                            "On this device",
                            modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(results, key = UserPlaylist::id) { playlist ->
                        val songs = remember(playlist.songUris, byUri) { playlist.songUris.mapNotNull(byUri::get) }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .clickable { onSelectedPlaylist(playlist.id) }
                                .padding(ListItemInset),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val first = songs.firstOrNull()
                            if (playlist.coverUri != null) {
                                PlaylistCover(playlist.coverUri, Modifier.size(62.dp))
                            } else if (first != null) {
                                LibraryArtwork(first, viewModel, Modifier.size(62.dp), RoundedCornerShape(18.dp), Icons.AutoMirrored.Filled.QueueMusic)
                            } else {
                                Surface(Modifier.size(62.dp), RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) }
                                }
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${songs.size} ${if (songs.size == 1) "song" else "songs"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { if (songs.isNotEmpty()) viewModel.playCollection(songs) }, enabled = songs.isNotEmpty()) {
                                Icon(Icons.Default.PlayArrow, "Play ${playlist.name}")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (smartSelection != null) {
        SmartPlaylistDetail(
            name = smartSelection.first,
            songs = smartSelection.second,
            rejected = selectedPlaylistId == REJECTED_PLAYLIST_ID,
            state = state,
            viewModel = viewModel,
            onBack = { onSelectedPlaylist(null) },
            onOpenReview = onOpenReview,
            modifier = modifier,
        )
        return
    }

    checkNotNull(selected)
    var confirmDelete by remember(selected.id) { mutableStateOf(false) }
    val songs = remember(selected.songUris, byUri) { selected.songUris.distinct().mapNotNull(byUri::get) }
    var adding by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    if (adding) AddSongsPicker(state, selected, viewModel) { adding = false }
    if (merging) {
        var queryText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { merging = false },
            title = { Text("Copy songs from") },
            text = {
                Column {
                    SearchField(queryText, "Find a playlist") { queryText = it }
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(state.playlists.filter { it.id != selected.id && it.name.contains(queryText, true) }) { source ->
                            val available = source.songUris.filter { it in byUri && it !in selected.songUris }
                            TextButton(enabled = available.isNotEmpty(), onClick = {
                                    viewModel.addToPlaylists(setOf(selected.id), available)
                                    merging = false
                            }) { Text("${source.name} · ${songCount(available.size)}") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { merging = false }) { Text("Cancel") } },
        )
    }
    var showCopy by remember { mutableStateOf<SongRef?>(null) }
    showCopy?.let { PlaylistPicker(state, listOf(it.uri), viewModel, { showCopy = null }) }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onSelectedPlaylist(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to playlists") }
            Column(Modifier.weight(1f)) {
                Text(selected.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${songCount(songs.size)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.DeleteOutline, "Delete playlist") }
            FilledIconButton(onClick = { if (songs.isNotEmpty()) viewModel.playCollection(songs) }, enabled = songs.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, "Play playlist")
            }
        }
        if (songs.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Choose your first songs", style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
                Button(onClick = { adding = true }) { Text("Add songs") }
                if (state.playlists.size > 1) TextButton(onClick = { merging = true }) { Text("Copy from playlist") }
                TextButton(onClick = { coverPicker.launch(arrayOf("image/*")) }) { Text("Choose a cover") }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Button(onClick = { adding = true }) { Text("Add songs") } }
                if (state.playlists.size > 1) item { OutlinedButton(onClick = { merging = true }) { Text("Copy from playlist") } }
                item { OutlinedButton(onClick = { viewModel.duplicatePlaylist(selected.id) }) { Text("Duplicate") } }
                item { OutlinedButton(onClick = { viewModel.quickFillPlaylist(selected.id) }) { Text("Quick fill") } }
                item { OutlinedButton(onClick = { coverPicker.launch(arrayOf("image/*")) }) { Text("Cover") } }
                item { OutlinedButton(onClick = { exportM3u.launch("${selected.name}.m3u8") }) { Text("Export M3U") } }
            }
            LazyColumn(
                contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(songs, key = { _, song -> song.uri }) { index, song ->
                    Row(
                        Modifier
                            .animateItem(fadeInSpec = tween(150), fadeOutSpec = tween(120), placementSpec = tween(190))
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { viewModel.playCollection(songs, song) }
                            .padding(ListItemInset),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LibraryArtwork(song, viewModel, Modifier.size(52.dp), RoundedCornerShape(15.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TrackActions(song, index, songs.lastIndex, onMove = { next ->
                                viewModel.movePlaylistSong(selected.id, selected.songUris.indexOf(song.uri), selected.songUris.indexOf(songs[next].uri))
                            }, onRemove = { viewModel.removeFromPlaylist(selected.id, song) }, destination = "playlist",
                            onCopy = { showCopy = song })
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${selected.name}?") },
            text = { Text("The songs stay on your device. Only this playlist will be removed.") },
            confirmButton = {
                Button(onClick = { viewModel.deletePlaylist(selected.id); onSelectedPlaylist(null); confirmDelete = false }) {
                    Text("Delete playlist")
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DecisionPlaylist(
    accepted: Boolean,
    songs: List<SongRef>,
    state: AppUiState,
    viewModel: MusicViewModel,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val name = if (accepted) "Accepted" else "Rejected"
    val accent = if (accepted) SwipeTuneTokens.Keep else SwipeTuneTokens.Reject
    val background = if (accepted) SwipeTuneTokens.KeepContainer else SwipeTuneTokens.RejectContainer
    Surface(modifier = modifier, onClick = onOpen, shape = RoundedCornerShape(24.dp),
        color = background, contentColor = accent) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                    if (songs.isEmpty()) {
                        Icon(if (accepted) Icons.Default.Check else Icons.Default.Close, null, Modifier.size(30.dp))
                    } else {
                        songs.take(3).asReversed().forEachIndexed { index, song ->
                            val depth = minOf(songs.size, 3) - index - 1
                            LibraryArtwork(song, viewModel,
                                Modifier.size(44.dp).graphicsLayer {
                                    rotationZ = depth * 8f
                                    translationX = (depth * 6).dp.toPx()
                                    translationY = (-depth * 2).dp.toPx()
                                }, RoundedCornerShape(12.dp))
                        }
                    }
                }
                if (songs.isNotEmpty()) {
                    IconButton(onClick = { viewModel.playCollection(songs) },
                        colors = IconButtonDefaults.iconButtonColors(containerColor = accent.copy(alpha = .16f), contentColor = accent)) {
                        Icon(Icons.Default.PlayArrow, "Play $name")
                    }
                }
            }
            Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
            Text(songCount(songs.size), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SmartPlaylistDetail(
    name: String,
    songs: List<SongRef>,
    rejected: Boolean,
    state: AppUiState,
    viewModel: MusicViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenReview: (() -> Unit)? = null,
    switchResults: ((Boolean) -> Unit)? = null,
) {
    var confirmDeleteAll by remember(rejected) { mutableStateOf(false) }
    var deleteSong by remember(rejected) { mutableStateOf<SongRef?>(null) }
    var addAll by remember(rejected) { mutableStateOf(false) }
    val context = LocalContext.current
    if (addAll) PlaylistPicker(state, songs.map(SongRef::uri), viewModel, { addAll = false })
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, if (switchResults != null) "Back" else "Back to playlists")
            }
            Column(Modifier.weight(1f)) {
                Text(if (switchResults != null) "Review results" else name, style = MaterialTheme.typography.titleLarge)
                if (switchResults == null) Text(songCount(songs.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (songs.isNotEmpty()) FilledIconButton(onClick = { viewModel.playCollection(songs) }) {
                Icon(Icons.Default.PlayArrow, "Play $name")
            }
        }
        if (switchResults != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenEdge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !rejected, onClick = { switchResults(false) },
                    label = { Text("Accepted ${state.acceptedSongs.size}") })
                FilterChip(selected = rejected, onClick = { switchResults(true) },
                    label = { Text("Rejected ${state.rejectedSongs.size}") })
            }
        }
        if (songs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (rejected) {
                Text("Hidden from your library. Restore a song to bring it back.", Modifier.weight(1f).padding(end = 10.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    onClick = { confirmDeleteAll = true },
                    enabled = songs.isNotEmpty() && !state.isDeleting,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Icon(Icons.Default.DeleteOutline, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete all")
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(onClick = {
                            context.startActivity(Intent(context, SpotifyActivity::class.java).putExtra(SpotifyActivity.OPEN_ACCEPTED, true))
                        }) { Text("Match in Spotify") }
                    }
                    item { OutlinedButton(onClick = { addAll = true }) { Text("Add all to playlist") } }
                    item { OutlinedButton(onClick = { viewModel.improvements.showSongs(SongFilter.ACCEPTED) }) {
                        Text("Check song details")
                    } }
                }
            }
        }
        if (songs.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.Center) {
                Text(if (rejected) "Nothing hidden" else "No accepted songs yet", style = MaterialTheme.typography.headlineSmall)
                Text(if (rejected) "Songs you reject in Review stay here until you restore or delete them."
                    else "Keep songs in Review to collect them here. Then add them to a playlist or match them in Spotify.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onOpenReview != null) Button(onClick = onOpenReview, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Open Review")
                }
            }
        } else {
            val listState = rememberLazyListState()
            LaunchedEffect(rejected) { listState.scrollToItem(0) }
            Box(Modifier.weight(1f)) {
                LazyColumn(
                    state = listState, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(songs, key = SongRef::uri) { song ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { viewModel.playCollection(songs, song) }.padding(ListItemInset),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LibraryArtwork(song, viewModel, Modifier.size(52.dp), RoundedCornerShape(15.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (rejected) {
                                IconButton(onClick = { viewModel.restore(song) }) {
                                    Icon(Icons.Default.Restore, "Restore ${song.title} to library")
                                }
                                IconButton(onClick = { deleteSong = song }, enabled = !state.isDeleting) {
                                    Icon(Icons.Default.DeleteOutline, "Delete ${song.title} from device")
                                }
                            } else {
                                var more by remember { mutableStateOf(false) }
                                var adding by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "Options for ${song.title}") }
                                    DropdownMenu(more, { more = false }) {
                                        DropdownMenuItem(text = { Text("Add to playlist") },
                                            onClick = { more = false; adding = true })
                                        DropdownMenuItem(text = { Text("Song details") },
                                            onClick = { more = false; viewModel.improvements.details(song) })
                                        DropdownMenuItem(text = { Text("Match in Spotify") },
                                            onClick = { more = false; context.matchOnSpotify(song) })
                                        DropdownMenuItem(text = { Text("Review again") },
                                            onClick = { more = false; viewModel.clearReviewDecision(song) })
                                    }
                                }
                                if (adding) PlaylistPicker(state, listOf(song.uri), viewModel, { adding = false })
                            }
                        }
                    }
                }
                ExpressiveVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            icon = { Icon(Icons.Default.Warning, null) },
            title = { Text("Delete all rejected files?") },
            text = { Text("This permanently removes ${songs.size} ${if (songs.size == 1) "song" else "songs"} from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteAll = false
                        viewModel.requestDeleteRejected()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Delete all") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") } },
        )
    }
    deleteSong?.let { song ->
        AlertDialog(
            onDismissRequest = { deleteSong = null },
            icon = { Icon(Icons.Default.DeleteOutline, null) },
            title = { Text("Delete this song?") },
            text = { Text("${song.title} will be permanently removed from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteSong = null
                        viewModel.requestDeleteSong(song)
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

@Composable
private fun PlaylistCover(uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use(android.graphics.BitmapFactory::decodeStream)
            }.getOrNull()
        }
    }
    Surface(modifier, RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        bitmap?.let { Image(it.asImageBitmap(), "Custom playlist cover", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) }
    }
}

@Composable
private fun EmptyLibraryResult(query: String, view: LibraryView, modifier: Modifier = Modifier, browseSongs: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), verticalArrangement = Arrangement.Center) {
        val icon = when {
            query.isNotBlank() -> Icons.Default.Search
            view == LibraryView.FAVORITES -> Icons.Default.FavoriteBorder
            else -> Icons.Default.LibraryMusic
        }
        Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(when {
                query.isNotBlank() -> "No matches for “$query”"
                view == LibraryView.HISTORY -> "No listening history yet"
                else -> "No ${view.label.lowercase()} yet"
            }, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(when {
                query.isNotBlank() -> "Try a shorter search."
                view == LibraryView.FAVORITES -> "Tap a heart to save a song here."
                else -> "Songs you play will appear here, most recent first."
            }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (query.isBlank() && browseSongs != null) {
            Button(onClick = browseSongs, modifier = Modifier.padding(top = 16.dp)) { Text("Browse songs") }
        }
    }
}

@Composable
private fun AlbumGrid(
    gridState: LazyGridState,
    groups: Map<String, List<SongRef>>,
    viewModel: MusicViewModel,
    modifier: Modifier,
    onOpen: (String) -> Unit,
) {
    val entries = remember(groups) { groups.entries.sortedBy { it.key.lowercase() } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        state = gridState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        gridItems(entries, key = { it.key }) { (key, tracks) ->
            val first = tracks.first()
            val name = first.album
            val artist = remember(tracks) {
                first.albumArtist.ifBlank { if (tracks.all { it.artist == first.artist }) first.artist else "Various artists" }
            }
            Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open $name") { onOpen(key) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    LibraryArtwork(first, viewModel, Modifier.fillMaxSize(), RoundedCornerShape(20.dp), Icons.Default.Album, large = true)
                    FilledIconButton(onClick = { viewModel.playCollection(tracks) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(48.dp)) {
                        Icon(Icons.Default.PlayArrow, "Play $name")
                    }
                }
                Text(name, Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LibraryCollections(
    listState: LazyListState,
    groups: Map<String, List<SongRef>>,
    viewModel: MusicViewModel,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onOpen: (String) -> Unit,
) {
    val entries = remember(groups) { groups.entries.sortedBy { it.key.lowercase() } }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(entries, key = { it.key }) { (name, songs) ->
            val first = remember(songs) {
                songs.minWithOrNull(compareBy<SongRef>({ it.trackNumber.takeIf { number -> number > 0 } ?: Int.MAX_VALUE }, { it.title }))
            } ?: return@items
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { onOpen(name) }.padding(ListItemInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryArtwork(first, viewModel, Modifier.size(62.dp), RoundedCornerShape(if (icon == Icons.Default.Person) 31.dp else 18.dp), icon)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text("${songs.size} ${if (songs.size == 1) "song" else "songs"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledIconButton(onClick = { viewModel.playCollection(songs) }) {
                    Icon(Icons.Default.PlayArrow, "Play $name")
                }
            }
        }
    }
}

private val AlbumSort.label: String
    get() = when (this) {
        AlbumSort.TRACK, AlbumSort.TRACK_DESC -> "Track number"
        AlbumSort.TITLE -> "Title"
        AlbumSort.ARTIST -> "Artist"
    }

@Composable
internal fun AlbumSortMenu(sort: AlbumSort, onChange: (AlbumSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = false,
            onClick = { expanded = true },
            label = { Text(sort.label) },
            leadingIcon = {
                if (sort == AlbumSort.TRACK_DESC) {
                    Icon(Icons.Default.ArrowDownward, "Descending", Modifier.size(18.dp))
                } else Icon(Icons.Default.ArrowUpward, "Ascending", Modifier.size(18.dp))
            },
            trailingIcon = { Icon(Icons.Default.ExpandMore, "Sort album", Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            AlbumSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(when (option) {
                        AlbumSort.TRACK -> "Track number · ascending"
                        AlbumSort.TRACK_DESC -> "Track number · descending"
                        else -> option.label
                    }) },
                    onClick = { expanded = false; onChange(option) },
                    trailingIcon = { if (option == sort) Icon(Icons.Default.Check, "Selected") },
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RelatedMusicSheet(
    name: String,
    isAlbum: Boolean,
    state: AppUiState,
    viewModel: MusicViewModel,
    close: () -> Unit,
) {
    // Browse the full local collection, even when playback started from filtered search results.
    val songs = remember(state.songs, state.decisions, name, isAlbum, state.albumSort) {
        val related = state.visibleSongs.filter { if (isAlbum) it.albumGroupKey == name else it.artist == name }
        librarySongsForView(related, emptySet(), emptyList(), "", LibrarySort.TITLE,
            if (isAlbum) LibraryView.ALBUMS else LibraryView.ARTISTS, state.albumSort)
    }
    if (songs.isEmpty()) {
        LaunchedEffect(Unit) { close() }
        return
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        CollectionDetail(if (isAlbum) songs.first().album else name, songs, isAlbum, state, viewModel, close,
            Modifier.fillMaxWidth().heightIn(max = windowSize().height * .82f), fromPlayer = true)
    }
}

@Composable
private fun CollectionDetail(
    name: String,
    songs: List<SongRef>,
    isAlbum: Boolean,
    state: AppUiState,
    viewModel: MusicViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    fromPlayer: Boolean = false,
) {
    val listState = rememberLazyListState()
    val multiDisc = isAlbum && remember(songs) { songs.any { it.discNumber > 1 } }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                if (fromPlayer) Icon(Icons.Default.Close, "Return to player")
                else Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to collections")
            }
            if (isAlbum && windowSize().width >= 360.dp) {
                LibraryArtwork(songs.first(), viewModel, Modifier.size(52.dp), RoundedCornerShape(14.dp), Icons.Default.Album)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${songCount(songs.size)} · ${formatExpressiveTime(songs.sumOf(SongRef::durationMs))}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!isAlbum) IconButton(onClick = { viewModel.playNext(songs) }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Play next") }
            FilledIconButton(onClick = {
                viewModel.playCollection(songs)
                if (fromPlayer) onBack()
            }) { Icon(Icons.Default.PlayArrow, "Play $name") }
        }
        if (isAlbum) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenEdge),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AlbumSortMenu(state.albumSort) { selected ->
                    if (state.albumSort != selected) {
                        viewModel.setAlbumSort(selected)
                        listState.requestScrollToItem(0)
                    }
                }
                IconButton(onClick = { viewModel.playNext(songs) }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "Play next")
                }
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = ScreenEdge, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(songs, key = SongRef::uri) { song ->
                Box(if (state.expressiveMotion) Modifier.animateItem(fadeInSpec = tween(150), fadeOutSpec = tween(120), placementSpec = tween(190)) else Modifier) {
                    ExpressiveSongRow(song, state, viewModel, isAlbum, multiDisc, allowSelection = !fromPlayer) {
                        viewModel.playCollection(songs, song)
                        if (fromPlayer) onBack()
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveVerticalScrollbar(
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
) {
    val metrics by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            val visible = layout.visibleItemsInfo.size
            ScrollbarMetrics(
                totalItems = total,
                visibleItems = visible,
                firstVisibleItem = listState.firstVisibleItemIndex,
                canScroll = listState.canScrollBackward || listState.canScrollForward,
            )
        }
    }
    if (!metrics.canScroll || metrics.totalItems <= 0) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val indicatorWidth by animateDpAsState(
        targetValue = if (dragging) 10.dp else 5.dp,
        animationSpec = tween(140),
        label = "library scrollbar width",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .72f)
    val indicatorColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier
            .fillMaxHeight()
            .width(28.dp)
            .pointerInput(metrics.totalItems) {
            fun scrollToPosition(y: Float) {
                val progress = (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                val target = (progress * (metrics.totalItems - 1)).roundToInt()
                scope.launch { listState.scrollToItem(target) }
            }
            detectDragGestures(
                onDragStart = { start ->
                    dragging = true
                    dragY = start.y
                    scrollToPosition(dragY)
                },
                onDragCancel = { dragging = false },
                onDragEnd = { dragging = false },
                onDrag = { change, amount ->
                    change.consume()
                    dragY = (dragY + amount.y).coerceIn(0f, size.height.toFloat())
                    scrollToPosition(dragY)
                },
            )
        },
    ) {
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val minThumbPx = with(density) { 48.dp.toPx() }
        val thumbHeight = (heightPx * metrics.visibleItems / metrics.totalItems.toFloat())
            .coerceIn(minThumbPx.coerceAtMost(heightPx), heightPx)
        val maxFirst = (metrics.totalItems - metrics.visibleItems).coerceAtLeast(1)
        val progress = (metrics.firstVisibleItem / maxFirst.toFloat()).coerceIn(0f, 1f)
        val thumbTop = progress * (heightPx - thumbHeight)
        val indicatorWidthPx = with(density) { indicatorWidth.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width - with(density) { 7.dp.toPx() }
            drawLine(trackColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = with(density) { 2.dp.toPx() }, cap = StrokeCap.Round)
            drawLine(
                indicatorColor,
                Offset(x, thumbTop),
                Offset(x, thumbTop + thumbHeight),
                strokeWidth = indicatorWidthPx,
                cap = StrokeCap.Round,
            )
        }
    }
}

private data class ScrollbarMetrics(
    val totalItems: Int,
    val visibleItems: Int,
    val firstVisibleItem: Int,
    val canScroll: Boolean,
)

@Composable
private fun EmptyLibrary(state: AppUiState, viewModel: MusicViewModel, chooseFolder: () -> Unit,
    openRejected: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val permission = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
    val allowed = androidx.core.content.ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.LibraryMusic, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(14.dp))
        if (state.songs.isNotEmpty()) {
            Text("No visible songs", style = MaterialTheme.typography.headlineSmall)
            Text("All your songs are in Rejected. You can restore them anytime.")
            Button(onClick = openRejected, modifier = Modifier.padding(top = 14.dp)) { Text("View rejected songs") }
        } else {
            Text(if (allowed) "No songs found" else "Find your music", style = MaterialTheme.typography.headlineSmall)
            Text(if (allowed) "Add music to this device or choose a folder." else "Allow music access in Android settings or choose a single folder.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (allowed) Button(onClick = viewModel::rescanLibrary) { Text("Scan again") }
            else Button(onClick = {
                    context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }) { Text("Open app settings") }
            TextButton(onClick = chooseFolder) { Text("Choose folder") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpressiveSongRow(
    song: SongRef, state: AppUiState, viewModel: MusicViewModel,
    isAlbum: Boolean = false, multiDisc: Boolean = false, allowSelection: Boolean = true, onClick: () -> Unit,
) {
    val playing = song.uri == state.nowPlayingUri
    // Only invalidate affected rows on transport, history and selection changes.
    SongRowContent(
        song, viewModel, isAlbum, multiDisc, allowSelection, playing,
        animating = playing && state.isPlaying,
        selecting = allowSelection && state.selectedSongUris.isNotEmpty(),
        selected = allowSelection && song.uri in state.selectedSongUris,
        favoriteSong = state.isFavorite(song),
        motion = state.expressiveMotion,
        compact = state.compactLibraryRows,
        onClick = onClick,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRowContent(
    song: SongRef, viewModel: MusicViewModel, isAlbum: Boolean, multiDisc: Boolean, allowSelection: Boolean,
    playing: Boolean, animating: Boolean, selecting: Boolean, selected: Boolean, favoriteSong: Boolean,
    motion: Boolean, compact: Boolean, onClick: () -> Unit,
) {
    // Compose a menu only after its first open. Keep it mounted for the exit animation.
    var showMenu by remember(song.uri) { mutableStateOf<Boolean?>(null) }
    var showPlaylistPicker by remember(song.uri) { mutableStateOf(false) }
    var confirmDelete by remember(song.uri) { mutableStateOf(false) }
    val corner by animateDpAsState(
        targetValue = if (playing || selected) 22.dp else 14.dp,
        animationSpec = tween(180),
        label = "song row shape",
    )
    val container by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = .92f)
            playing -> playerLight().accent.copy(alpha = .145f)
            else -> Color.Transparent
        },
        animationSpec = tween(180),
        label = "song row state",
    )
    val shape = RoundedCornerShape(corner)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .combinedClickable(
                onClick = { if (!selecting) onClick() else viewModel.toggleSongSelection(song) },
                onLongClick = if (allowSelection) ({ viewModel.toggleSongSelection(song) }) else null,
        )
            .padding(horizontal = ListItemInset, vertical = if (compact) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isAlbum) {
            val number = song.trackNumber.takeIf { it > 0 }
            val disc = song.discNumber.coerceAtLeast(1)
            Column(
                modifier = Modifier.width(if (multiDisc) 52.dp else 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    number?.toString() ?: "—",
                    modifier = Modifier.semantics { contentDescription = number?.let { "Track $it" } ?: "No track number" },
                    style = MaterialTheme.typography.titleMedium,
                color = if (playing) playerLight().accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (multiDisc && (number != null || song.discNumber > 0)) {
                    Text("Disc $disc", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                LibraryArtwork(song, viewModel, Modifier.size(52.dp), RoundedCornerShape(14.dp))
                if (playing) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .54f), RoundedCornerShape(14.dp)))
                    PlayingBars(animating, motion, Color.White)
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                fontWeight = if (playing || selected) FontWeight.Bold else FontWeight.Medium,
                color = if (playing && !selected) playerLight().accent else LocalContentColor.current)
            val subtitle = if (isAlbum || song.album.isBlank() || song.album.equals(song.title, true)) song.artist
                else "${song.artist} · ${song.album}"
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
        }
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        } else {
            if (playing && isAlbum) {
                PlayingBars(animating, motion)
            }
            IconButton(onClick = { viewModel.toggleFavorite(song) }) {
                AnimatedContent(
                    targetState = favoriteSong,
                    transitionSpec = {
                        if (motion) scaleIn(spring(stiffness = 560f), initialScale = .55f) + fadeIn() togetherWith scaleOut(tween(100)) + fadeOut()
                        else fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                    },
                    label = "favorite song",
                ) { favorite ->
                    Icon(
                        if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        if (favorite) "Remove from favorites" else "Add to favorites",
                        tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, "More options for ${song.title}")
                }
                if (showMenu != null) DropdownMenu(expanded = showMenu == true, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        onClick = { viewModel.playNext(listOf(song)); showMenu = false },
                        leadingIcon = { Icon(Icons.Default.SkipNext, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
                        onClick = { viewModel.appendToQueue(listOf(song)); showMenu = false },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Add to playlist") },
                        onClick = {
                            showMenu = false
                            showPlaylistPicker = true
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Song details") },
                        onClick = { showMenu = false; viewModel.improvements.details(song) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ManageSearch, null) },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Delete from device") },
                        onClick = {
                            showMenu = false
                            confirmDelete = true
                        },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Default.DeleteOutline, null) },
            title = { Text("Delete this song?") },
            text = { Text("${song.title} will be permanently removed from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        viewModel.requestDeleteSong(song)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (showPlaylistPicker) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        PlaylistPicker(state, listOf(song.uri), viewModel, { showPlaylistPicker = false })
    }
}

@Composable
internal fun LibraryArtwork(
    song: SongRef,
    viewModel: MusicViewModel,
    modifier: Modifier,
    shape: RoundedCornerShape,
    fallback: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.MusicNote,
    large: Boolean = false,
) {
    var artwork by remember(song.uri, song.edit) { mutableStateOf(viewModel.cachedArtwork(song)) }
    LaunchedEffect(song.uri, song.edit, large) {
        if (artwork == null || large) artwork = viewModel.loadArtwork(song, large)
    }
    Surface(modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (artwork != null) {
            artwork?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        } else {
            Box(contentAlignment = Alignment.Center) { Icon(fallback, null, tint = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun CompactGlassPlayer(state: AppUiState, viewModel: MusicViewModel, onOpenPlayer: () -> Unit) {
    FrostedSurface(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenEdge, vertical = 6.dp)
            .verticalPlayerGesture(up = true, enabled = true, onCommit = onOpenPlayer),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomEnd = 22.dp, bottomStart = 22.dp),
    ) {
        if (windowSize().height < 480.dp) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open player", onClick = onOpenPlayer)
                    .padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ExpressiveArtwork(state, Modifier.size(44.dp).playerCover(false), RoundedCornerShape(14.dp))
                Text(state.metadata?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 12.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f)) { ExpressiveSeekBar(state, viewModel, showTime = false, compact = true) }
                MorphingPlayButton(state.isPlaying, viewModel::togglePlayPause, Modifier.size(48.dp))
                IconButton(onClick = viewModel::nextVisibleSong) { Icon(Icons.Default.SkipNext, "Next song") }
            }
        } else Column(Modifier.clickable(onClickLabel = "Open player", onClick = onOpenPlayer).padding(horizontal = 12.dp)) {
            Row(Modifier.padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ExpressiveArtwork(state, Modifier.size(56.dp).playerCover(false), RoundedCornerShape(17.dp))
                AnimatedContent(
                    targetState = Triple(
                        state.nowPlayingUri,
                        state.metadata?.title ?: "Loading…",
                        state.metadata?.artist.orEmpty(),
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    transitionSpec = {
                        if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                        else (fadeIn(tween(220)) + slideInVertically(tween(300)) { it / 3 }) togetherWith
                            (fadeOut(tween(130)) + slideOutVertically(tween(220)) { -it / 4 })
                    },
                    label = "mini player track",
                ) { (_, title, artist) ->
                    Column {
                        Text(
                            title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            artist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (windowSize().width >= 380.dp)
                    IconButton(onClick = viewModel::previousVisibleSong) { Icon(Icons.Default.SkipPrevious, "Previous song") }
                MorphingPlayButton(state.isPlaying, viewModel::togglePlayPause, Modifier.size(54.dp))
                IconButton(onClick = viewModel::nextVisibleSong) { Icon(Icons.Default.SkipNext, "Next song") }
            }
            ExpressiveSeekBar(state, viewModel, showTime = false, compact = true)
        }
    }
}

@Composable
private fun ExpressiveReview(
    state: AppUiState,
    viewModel: MusicViewModel,
    onClose: () -> Unit,
    onOpenDecisions: () -> Unit,
) {
    BackHandler(onBack = onClose)
    LaunchedEffect(state.currentSwipeSong?.uri) {
        val current = state.currentSwipeSong
        if (current != null && current.uri != state.nowPlayingUri) viewModel.playReviewSong(current)
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close Review")
            }
            Column(Modifier.weight(1f)) {
                Text("Review", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${state.swipeCursor} of ${state.swipeOrder.size} reviewed · ${state.reviewFolderName ?: "All music"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.currentSwipeSong != null && state.decisions.isNotEmpty()) TextButton(onClick = onOpenDecisions) {
                Text("Results")
            }
        }
        Spacer(Modifier.height(10.dp))
        if (state.currentSwipeSong != null) {
            LinearProgressIndicator(
                progress = { state.swipeCursor.toFloat() / state.swipeOrder.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp), color = playerLight().accent,
            )
        }

        val song = state.currentSwipeSong
        if (song == null) {
            ExpressiveReviewComplete(state, viewModel, onOpenDecisions)
        } else if (windowSize().height < 480.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveSwipeCard(state, song, onReject = { viewModel.decide(ReviewDecision.REJECTED) },
                    onKeep = { viewModel.decide(ReviewDecision.KEPT) }, modifier = Modifier.weight(1f))
                Column(Modifier.weight(1.25f).verticalScroll(rememberScrollState())) {
                    ReviewTransport(state, viewModel)
                    DecisionControls(state, viewModel)
                }
            }
        } else {
            ExpressiveSwipeCard(
                state = state,
                song = song,
                onReject = { viewModel.decide(ReviewDecision.REJECTED) },
                onKeep = { viewModel.decide(ReviewDecision.KEPT) },
                modifier = Modifier.weight(1f),
            )
            ReviewTransport(state, viewModel)
            DecisionControls(state, viewModel)
            Text(
                "Swipe left to reject · right to keep",
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ExpressiveSwipeCard(
    state: AppUiState,
    song: SongRef,
    onReject: () -> Unit,
    onKeep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var drag by remember(song.uri) { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 92.dp.toPx() }
    val offset by animateFloatAsState(drag, if (drag == 0f && state.expressiveMotion)
        spring(stiffness = 480f, dampingRatio = .84f) else tween(0), label = "review card")
    val progress = (abs(drag) / threshold).coerceIn(0f, 1f)
    val haptics = LocalHapticFeedback.current
    val keep by rememberUpdatedState(onKeep)
    val reject by rememberUpdatedState(onReject)
    val neutral = lerp(MaterialTheme.colorScheme.surfaceContainer, playerLight().accent, .085f)
    val tint = when {
        drag > 0f -> lerp(neutral, SwipeTuneTokens.KeepContainer, progress)
        drag < 0f -> lerp(neutral, SwipeTuneTokens.RejectContainer, progress)
        else -> neutral
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (state.expressiveMotion) {
                    translationX = offset
                    rotationZ = (offset / threshold).coerceIn(-2f, 2f) * 4f
                }
            }
            .pointerInput(song.uri, threshold) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val distance = drag
                        drag = 0f
                        if (distance >= threshold) keep()
                        else if (distance <= -threshold) reject()
                    },
                    onDragCancel = { drag = 0f },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val wasReady = abs(drag) >= threshold
                        drag = (drag + amount).coerceIn(-2f * threshold, 2f * threshold)
                        if (!wasReady && abs(drag) >= threshold) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                )
            },
        shape = RoundedCornerShape(topStart = 38.dp, topEnd = 24.dp, bottomEnd = 38.dp, bottomStart = 24.dp),
        color = tint,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .32f)),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
            val compact = maxHeight < 440.dp
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.Start) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ExpressiveArtwork(
                        state, Modifier.size(minOf(maxHeight, maxWidth)),
                        RoundedCornerShape(22.dp),
                    )
                }
                Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
                Text(
                    state.metadata?.title ?: song.title,
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    state.metadata?.artist ?: song.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                state.metadata?.album?.takeIf { it.isNotBlank() && !it.equals(song.title, true) }?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            DecisionPill(
                text = "KEEP",
                icon = { Icon(Icons.Default.Check, null) },
                color = SwipeTuneTokens.Keep,
                modifier = Modifier.align(Alignment.TopStart).alpha((drag / threshold).coerceIn(0f, 1f)),
            )
            DecisionPill(
                text = "REJECT",
                icon = { Icon(Icons.Default.Close, null) },
                color = SwipeTuneTokens.Reject,
                modifier = Modifier.align(Alignment.TopEnd).alpha((-drag / threshold).coerceIn(0f, 1f)),
            )
        }
    }
}

@Composable
private fun DecisionPill(
    text: String,
    icon: @Composable () -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = .88f), RoundedCornerShape(18.dp))
            .border(2.dp, color, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon()
        Text(text, color = color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge)
    }
}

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
private fun ExpressiveArtwork(state: AppUiState, modifier: Modifier, shape: RoundedCornerShape) {
    val art = state.metadata?.artwork
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = state.nowPlayingUri to art,
            transitionSpec = {
                if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                else (fadeIn(tween(300)) + scaleIn(tween(380), initialScale = .96f)) togetherWith
                    (fadeOut(tween(170)) + scaleOut(tween(240), targetScale = 1.025f))
            },
            label = "album artwork change",
        ) { (_, artwork) ->
            if (artwork != null) {
                Image(
                    artwork.asImageBitmap(),
                    contentDescription = "Album artwork",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = .68f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayingBars(isPlaying: Boolean, motionEnabled: Boolean, color: Color = playerLight().accent) {
    if (!isPlaying || !motionEnabled) {
        Icon(Icons.Default.GraphicEq, if (isPlaying) "Playing" else "Current song paused", Modifier.size(24.dp), tint = color)
        return
    }
    val motion = rememberInfiniteTransition(label = "playing bars")
    val first by motion.animateFloat(
        initialValue = .35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), AnimationRepeatMode.Reverse),
        label = "playing bar one",
    )
    val second by motion.animateFloat(
        initialValue = 1f,
        targetValue = .25f,
        animationSpec = infiniteRepeatable(tween(430, easing = LinearEasing), AnimationRepeatMode.Reverse),
        label = "playing bar two",
    )
    val third by motion.animateFloat(
        initialValue = .5f,
        targetValue = .9f,
        animationSpec = infiniteRepeatable(tween(610, easing = LinearEasing), AnimationRepeatMode.Reverse),
        label = "playing bar three",
    )
    Row(
        Modifier.size(width = 24.dp, height = 26.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(3) { index ->
            Box(
                Modifier
                    .width(4.dp)
                    .height(22.dp)
                    .graphicsLayer {
                        val level = when (index) { 0 -> first; 1 -> second; else -> third }
                        scaleY = .32f + (.68f * level)
                    transformOrigin = TransformOrigin(.5f, 1f)
                }
                    .background(color, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun ReviewTransport(state: AppUiState, viewModel: MusicViewModel) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        ExpressiveSeekBar(state, viewModel, showTime = true)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { viewModel.seekBy(-10_000) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Default.FastRewind, "Back 10 seconds")
            }
            MorphingPlayButton(state.isPlaying, viewModel::togglePlayPause, Modifier.size(64.dp))
            IconButton(onClick = { viewModel.seekBy(10_000) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Default.FastForward, "Forward 10 seconds")
            }
        }
    }
}

@Composable
private fun MorphingPlayButton(isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val light = playerLight()
    val motion = LocalMotion.current
    val interaction = remember { MutableInteractionSource() }
    val corner by animateDpAsState(if (isPlaying) 20.dp else 48.dp,
        if (motion) spring(stiffness = 420f, dampingRatio = .78f) else tween(0), label = "play shape")
    FilledIconButton(
        onClick = onClick,
        modifier = modifier.pressResponse(interaction),
        shape = RoundedCornerShape(corner),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = light.accent, contentColor = light.ink),
        interactionSource = interaction,
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                if (motion) scaleIn(tween(150)) + fadeIn(tween(120)) togetherWith scaleOut(tween(100)) + fadeOut(tween(80))
                else fadeIn(tween(85)) togetherWith fadeOut(tween(85))
            },
            label = "play pause",
        ) { playing ->
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

@Composable
private fun DecisionControls(state: AppUiState, viewModel: MusicViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecisionButton(
            icon = { Icon(Icons.Default.Close, "Reject", modifier = Modifier.size(30.dp)) },
            color = SwipeTuneTokens.RejectContainer,
            contentColor = SwipeTuneTokens.Reject,
            onClick = { viewModel.decide(ReviewDecision.REJECTED) },
        )
        OutlinedButton(
            onClick = viewModel::undo,
            enabled = state.history.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 14.dp).height(48.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.Undo, null)
            Spacer(Modifier.width(7.dp))
            Text("Undo")
        }
        DecisionButton(
            icon = { Icon(Icons.Default.Check, "Keep", modifier = Modifier.size(30.dp)) },
            color = SwipeTuneTokens.KeepContainer,
            contentColor = SwipeTuneTokens.Keep,
            onClick = { viewModel.decide(ReviewDecision.KEPT) },
        )
    }
}

@Composable
private fun DecisionButton(
    icon: @Composable () -> Unit,
    color: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.size(64.dp),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 18.dp, bottomEnd = 26.dp, bottomStart = 18.dp),
        color = color,
        contentColor = contentColor,
        onClick = onClick,
    ) { Box(contentAlignment = Alignment.Center) { icon() } }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveSeekBar(
    state: AppUiState,
    viewModel: MusicViewModel,
    showTime: Boolean,
    compact: Boolean = false,
) {
    var dragging by remember(state.nowPlayingUri, state.durationMs) { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    var pendingSeekPosition by remember(state.nowPlayingUri) { mutableStateOf<Float?>(null) }
    var hapticStep by remember { mutableIntStateOf(-1) }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val positionMs by viewModel.positionMs.collectAsStateWithLifecycle()
    val currentPosition = positionMs.coerceIn(0, state.durationMs.coerceAtLeast(0)).toFloat()
    val smoothPosition = remember(state.nowPlayingUri) { Animatable(currentPosition) }
    val displayedPosition by remember(smoothPosition, state.durationMs) {
        derivedStateOf { if (dragging) scrubPosition else pendingSeekPosition ?: smoothPosition.value }
    }
    val amplitude by animateFloatAsState(
        targetValue = if (state.expressiveMotion && state.isPlaying && !dragging) 1f else 0f,
        animationSpec = tween(260),
        label = "seek wave life",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (dragging) 6.dp else if (compact) 10.dp else 14.dp,
        animationSpec = spring(stiffness = 520f, dampingRatio = .72f),
        label = "seek thumb width",
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (dragging) 26.dp else if (compact) 10.dp else 14.dp,
        animationSpec = spring(stiffness = 520f, dampingRatio = .72f),
        label = "seek thumb height",
    )
    val primary = playerLight().accent
    val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = .20f)

    LaunchedEffect(state.nowPlayingUri, currentPosition, dragging, state.isPlaying) {
        if (!dragging) {
            scrubPosition = currentPosition
            val pending = pendingSeekPosition
            val seekTolerance = maxOf(750f, duration * .005f)
            if (pending != null && abs(currentPosition - pending) <= seekTolerance) {
                smoothPosition.snapTo(currentPosition)
                pendingSeekPosition = null
            } else if (pending == null && abs(smoothPosition.value - currentPosition) > maxOf(1_500f, duration * .02f)) {
                smoothPosition.snapTo(currentPosition)
            } else if (pending == null) {
                smoothPosition.animateTo(
                    targetValue = currentPosition,
                    animationSpec = tween(if (state.isPlaying) 520 else 160, easing = LinearEasing),
                )
            }
        }
    }

    // Some encoders only support seeking to the nearest frame. Never pin the thumb there.
    LaunchedEffect(pendingSeekPosition) {
        if (pendingSeekPosition != null) {
            kotlinx.coroutines.delay(900)
            smoothPosition.snapTo(viewModel.positionMs.value.toFloat().coerceIn(0f, duration))
            pendingSeekPosition = null
        }
    }
    val seekModifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
        .semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(displayedPosition, 0f..duration)
        setProgress { target ->
            val value = target.coerceIn(0f, duration)
            scrubPosition = value
            pendingSeekPosition = value
            viewModel.seekTo(value.toLong())
            true
        }
    }
        .pointerInput(duration, state.nowPlayingUri) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            pendingSeekPosition = null
            dragging = true
            scrubPosition = (down.position.x / size.width.toFloat()).coerceIn(0f, 1f) * duration
            hapticStep = ((scrubPosition / duration) * 20).toInt()
            down.consume()
            drag(down.id) { change ->
                scrubPosition = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f) * duration
                val nextStep = ((scrubPosition / duration) * 20).toInt()
                if (nextStep != hapticStep) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    hapticStep = nextStep
                }
                change.consume()
            }
            val targetPosition = scrubPosition
            pendingSeekPosition = targetPosition
            viewModel.seekTo(targetPosition.toLong())
            dragging = false
        }
    }

    Column {
        BoxWithConstraints(seekModifier, contentAlignment = Alignment.CenterStart) {
            val thumbFraction by remember(smoothPosition, state.durationMs) {
                derivedStateOf { (displayedPosition / duration).coerceIn(0f, 1f) }
            }
            val thumbTravelPx = with(density) { (maxWidth - 14.dp).toPx().coerceAtLeast(0f) }
            LinearWavyProgressIndicator(
                progress = { thumbFraction },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp),
                color = primary,
                trackColor = inactive,
                stroke = Stroke(width = with(density) { (if (compact) 3.dp else 4.dp).toPx() }, cap = StrokeCap.Round),
                trackStroke = Stroke(width = with(density) { (if (compact) 3.dp else 4.dp).toPx() }, cap = StrokeCap.Round),
                gapSize = 7.dp,
                wavelength = if (compact) 24.dp else 28.dp,
                amplitude = { amplitude },
                waveSpeed = if (state.expressiveMotion && state.isPlaying && !dragging) 14.dp else 0.dp,
            )
            Box(
                Modifier
                    .padding(start = 7.dp)
                    .graphicsLayer {
                    translationX = thumbTravelPx * thumbFraction - thumbWidth.toPx() / 2f
                }
                    .size(width = thumbWidth, height = thumbHeight)
                    .background(primary, RoundedCornerShape(if (dragging) 4.dp else 50.dp)),
            )
        }
        if (showTime) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val elapsed by remember(smoothPosition, state.durationMs) { derivedStateOf { displayedPosition.toLong() / 1000 } }
                Text(formatExpressiveTime(elapsed * 1000), style = MaterialTheme.typography.labelMedium, color = primary)
                Text(formatExpressiveTime(state.durationMs), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ExpressiveReviewComplete(state: AppUiState, viewModel: MusicViewModel, onOpenDecisions: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(88.dp),
            shape = RoundedCornerShape(30.dp),
            color = SwipeTuneTokens.KeepContainer,
            contentColor = SwipeTuneTokens.Keep,
        ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Check, null, Modifier.size(48.dp)) } }
        Spacer(Modifier.height(24.dp))
        Text(if (state.reviewFolderName == null) "All caught up" else "Folder reviewed",
            style = MaterialTheme.typography.headlineLarge)
        Text(
            "Across your library · ${state.acceptedSongs.size} accepted · ${state.rejectedSongs.size} rejected",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onOpenDecisions) { Text("View results") }
        if (state.acceptedSongs.isNotEmpty()) {
            val context = LocalContext.current
            OutlinedButton(onClick = {
                context.startActivity(Intent(context, SpotifyActivity::class.java).putExtra(SpotifyActivity.OPEN_ACCEPTED, true))
            }, modifier = Modifier.padding(top = 8.dp)) { Text("Match Accepted songs in Spotify") }
        }
        TextButton(onClick = viewModel::undo, enabled = state.history.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Filled.Undo, null)
            Spacer(Modifier.width(8.dp))
            Text("Undo last decision")
        }
    }
}

@Composable
private fun ExpressiveReviewDecisions(state: AppUiState, viewModel: MusicViewModel, onBack: () -> Unit) {
    var rejected by rememberSaveable { mutableStateOf(state.acceptedSongs.isEmpty() && state.rejectedSongs.isNotEmpty()) }
    BackHandler(onBack = onBack)
    SmartPlaylistDetail(
        name = if (rejected) "Rejected" else "Accepted",
        songs = if (rejected) state.rejectedSongs else state.acceptedSongs,
        rejected = rejected, state = state, viewModel = viewModel, onBack = onBack,
        switchResults = { rejected = it },
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
    )
}

@Composable
private fun TrackActions(
    song: SongRef, index: Int, lastIndex: Int, onMove: (Int) -> Unit,
    onRemove: () -> Unit, destination: String, onCopy: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, "Options for ${song.title}") }
        DropdownMenu(expanded, { expanded = false }) {
            if (onCopy != null) DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { expanded = false; onCopy() })
            DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { expanded = false; onMove(index - 1) })
            DropdownMenuItem(text = { Text("Move down") }, enabled = index < lastIndex, onClick = { expanded = false; onMove(index + 1) })
            DropdownMenuItem(text = { Text("Remove from $destination") }, enabled = lastIndex > 0 || destination != "queue",
                onClick = { expanded = false; onRemove() })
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
private fun FullPlayerOverlay(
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

private enum class SettingsSection(val label: String) {
    HOME("Settings"), REVIEW("Review"), APPEARANCE("Appearance"), LIBRARY("Music library"),
    PLAYBACK("Playback"), TIMER("Sleep timer"), BACKUP("Backup & restore"), ABOUT("About SwipeTune")
}

@Composable
internal fun SettingsLink(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, summary: String, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (background, tint) = when (icon) {
        Icons.Default.MusicNote, Icons.Default.GraphicEq -> colors.primaryContainer to colors.onPrimaryContainer
        Icons.Default.Style, Icons.Default.Palette, Icons.Default.Timer -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(16.dp), color = background, contentColor = tint, modifier = Modifier.size(44.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReviewFolderPicker(folders: List<String>, scope: String?, choose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Icon(Icons.Default.Folder, null)
        Text(reviewScopeLabel(scope) ?: "All music", Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ExpandMore, null)
    }
    if (open) {
        var query by rememberSaveable { mutableStateOf("") }
        AlertDialog(onDismissRequest = { open = false }, title = { Text("Review folder") }, text = {
                Column {
                    if (folders.size > 5) SearchField(query, "Search folders") { query = it }
                    val matches = folders.filter { it.contains(query.trim(), true) }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item { DropdownMenuItem(text = { Text("All music") }, onClick = { choose(null); open = false },
                                trailingIcon = { if (scope == null) Icon(Icons.Default.Check, "Selected") }) }
                        items(matches) { folder ->
                            DropdownMenuItem(text = { Text(folder) }, onClick = { choose(pathScope(folder)); open = false },
                                trailingIcon = { if (scope == pathScope(folder)) Icon(Icons.Default.Check, "Selected") })
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } })
    }
}

@Composable
private fun ExpressiveSettings(
    state: AppUiState,
    viewModel: MusicViewModel,
    onChooseFolder: () -> Unit,
    onBack: () -> Unit,
    reviewOnly: Boolean,
    onStartReview: (String?) -> Unit,
    onOpenReviewDecisions: () -> Unit,
) {
    var section by rememberSaveable { mutableStateOf(if (reviewOnly) SettingsSection.REVIEW else SettingsSection.HOME) }
    val back: () -> Unit = {
        when {
            section == SettingsSection.HOME || (reviewOnly && section == SettingsSection.REVIEW) -> onBack()
            reviewOnly -> section = SettingsSection.REVIEW
            else -> section = SettingsSection.HOME
        }
    }
    BackHandler(onBack = back)
    val sectionStates = rememberSaveableStateHolder()
    val remaining = remember(state.decisions, state.songs) { state.songs.count { it.uri !in state.decisions } }
    val deadline = state.playbackPreferences.sleepDeadlineMs
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadline) {
        if (deadline == 0L) return@LaunchedEffect
        now = System.currentTimeMillis()
        while (deadline > now) {
            kotlinx.coroutines.delay(minOf(30_000L, deadline - now))
            now = System.currentTimeMillis()
        }
    }
    val timerText = if (deadline > now) "Stops in ${(deadline - now + 59_999) / 60_000} min" else "Off"
    val context = LocalContext.current
    var reviewScope by rememberSaveable { mutableStateOf<String?>(state.reviewFolderName) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(viewModel::exportBackup)
    }
    var pendingBackup by rememberSaveable { mutableStateOf<Uri?>(null) }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingBackup = uri
    }
    pendingBackup?.let { selected ->
        AlertDialog(
            onDismissRequest = { pendingBackup = null },
            title = { Text("Restore this backup?") },
            text = { Text("This replaces your playlists, review decisions, history and settings. Your music files stay on this device.") },
            confirmButton = { Button(onClick = { pendingBackup = null; viewModel.importBackup(selected) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { pendingBackup = null }) { Text("Cancel") } },
        )
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, if (section == SettingsSection.HOME) "Back to library" else "Back to settings")
            }
            Text(section.label, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimatedContent(section, modifier = Modifier.weight(1f), transitionSpec = {
                val direction = if (targetState == SettingsSection.HOME) -1 else 1
                if (!state.expressiveMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                else (fadeIn(tween(180)) + slideInHorizontally(tween(260)) { direction * it / 6 }) togetherWith
                    (fadeOut(tween(110)) + slideOutHorizontally(tween(200)) { -direction * it / 8 })
            }, label = "settings section") { page ->
            sectionStates.SaveableStateProvider(page.name) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = ScreenEdge, end = ScreenEdge, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (page == SettingsSection.HOME) {
                        item { SettingsLink(Icons.Default.MusicNote, "Spotify", "Sort playlists or match accepted songs") {
                                context.startActivity(Intent(context, SpotifyActivity::class.java))
                            } }
                        item { SettingsLink(Icons.Default.Style, "Review", if (remaining == 0 && state.songs.isNotEmpty())
                                "All caught up · ${state.acceptedSongs.size} accepted" else "${songCount(remaining)} left to review") { section = SettingsSection.REVIEW } }
                        item { HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) }
                        item { SettingsLink(Icons.Default.LibraryMusic, "Music library", "Folders, duplicates, song details and covers") { section = SettingsSection.LIBRARY } }
                        item { SettingsLink(Icons.Default.Palette, "Appearance", "${state.themeMode.name.lowercase().replaceFirstChar(Char::uppercase)} theme, colors and motion") { section = SettingsSection.APPEARANCE } }
                        item { SettingsLink(Icons.Default.GraphicEq, "Playback", "Equalizer and track transitions") { section = SettingsSection.PLAYBACK } }
                        item { SettingsLink(Icons.Default.Timer, "Sleep timer", timerText) { section = SettingsSection.TIMER } }
                        item { HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) }
                        item { SettingsLink(Icons.Default.Restore, "Backup & restore", "Save or recover your library data") { section = SettingsSection.BACKUP } }
                        item { SettingsLink(Icons.Default.Info, "About SwipeTune", "Version ${BuildConfig.VERSION_NAME}") { section = SettingsSection.ABOUT } }
                    }
                    if (page == SettingsSection.APPEARANCE) item {
                        SettingsPanel("Theme & layout") {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(ThemeMode.entries) { mode ->
                                    val selected = state.themeMode == mode
                                    Surface(
                                        onClick = { viewModel.setThemeMode(mode) },
                                        shape = RoundedCornerShape(18.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                                            Text(mode.name.lowercase().replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Use phone colors", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Build the palette from your Android wallpaper.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                Switch(checked = state.dynamicColor, onCheckedChange = viewModel::setDynamicColor)
                            }
                            AppearanceSwitch("Artwork atmosphere", "Use the current cover as a soft player backdrop.", state.artworkAtmosphere, viewModel::setArtworkAtmosphere)
                            AppearanceSwitch("Expressive motion", "Animate screen changes and the playback wave.", state.expressiveMotion, viewModel::setExpressiveMotion)
                            AppearanceSwitch("Compact library rows", "Fit more songs on screen without shrinking touch targets.", state.compactLibraryRows, viewModel::setCompactLibraryRows)
                        }
                    }
                    if (page == SettingsSection.LIBRARY) item {
                        SettingsPanel("On this device") {
                            Text(
                                "${state.songs.size} indexed songs · ${state.rejectedSongs.size} hidden by Review",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(onClick = viewModel::rescanLibrary, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp)) {
                                    Icon(Icons.Default.Refresh, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Rescan")
                                }
                                OutlinedButton(onClick = onChooseFolder, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp)) {
                                    Icon(Icons.Default.FolderOpen, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Add folder")
                                }
                            }
                            SettingsLink(Icons.AutoMirrored.Filled.ManageSearch, "Improve library", "Find duplicates, fix tags and choose covers") {
                                viewModel.improvements.home()
                            }
                        }
                    }
                    if (page == SettingsSection.REVIEW) item {
                        val reviewFolders = remember(state.songs) { state.songs.map { it.folderKey }.distinct().sorted() }
                        val reviewCandidates = remember(state.songs, state.decisions, reviewScope) {
                            if (reviewScope == null) remaining else state.songs.count { song ->
                                song.uri !in state.decisions && song.inReviewScope(reviewScope)
                            }
                        }
                        SettingsPanel("Choose your music") {
                            Text("Keep songs you want to hear. Rejected songs are hidden, and you can restore them at any time.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ReviewFolderPicker(reviewFolders, reviewScope) { reviewScope = it }
                            if (reviewCandidates > 0) Button(
                                onClick = { onStartReview(reviewScope) },
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Icon(Icons.Default.Style, null)
                                Spacer(Modifier.width(8.dp))
                                Text(when {
                                        state.reviewFolderName == reviewScope && state.swipeCursor > 0 -> "Continue · $reviewCandidates left"
                                        else -> "Start review · ${songCount(reviewCandidates)}"
                                })
                            }
                            if (state.songs.isEmpty()) {
                                Button(onClick = { section = SettingsSection.LIBRARY }) { Text("Find music") }
                            } else if (reviewCandidates == 0) {
                                Text(if (reviewScope == null) "All caught up" else "Folder reviewed",
                                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                            }
                            if (state.decisions.isNotEmpty()) OutlinedButton(
                                onClick = onOpenReviewDecisions,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Text("Accepted ${state.acceptedSongs.size} · Rejected ${state.rejectedSongs.size}")
                            }
                            Text(
                                if (state.songs.isEmpty()) "Select a folder or scan your device first."
                                else if (reviewCandidates > 0) "Your place is saved when you leave Review."
                                else if (state.acceptedSongs.isNotEmpty()) "Open your results to make a playlist or match accepted songs in Spotify."
                                else "You can restore hidden songs in Rejected.",
                                modifier = Modifier.padding(top = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (page == SettingsSection.PLAYBACK) item {
                        SettingsPanel("Sound") {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Equalizer", style = MaterialTheme.typography.titleMedium)
                                    Text("Adjust the sound on this device.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = state.playbackPreferences.equalizerEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.updatePlaybackPreferences { it.copy(equalizerEnabled = enabled) }
                                    },
                                )
                            }
                            if (state.playbackPreferences.equalizerEnabled) {
                                var bassDragging by remember { mutableStateOf(false) }
                                var loudnessDragging by remember { mutableStateOf(false) }
                                val bassState = remember { SliderState(state.playbackPreferences.bassBoost.toFloat(), 0, 0f..1000f) }
                                val loudnessState = remember { SliderState(state.playbackPreferences.loudnessGainMb.toFloat(), 0, 0f..2000f) }
                                LaunchedEffect(state.playbackPreferences.bassBoost, bassDragging) {
                                    if (!bassDragging) bassState.value = state.playbackPreferences.bassBoost.toFloat()
                                }
                                LaunchedEffect(state.playbackPreferences.loudnessGainMb, loudnessDragging) {
                                    if (!loudnessDragging) loudnessState.value = state.playbackPreferences.loudnessGainMb.toFloat()
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Preset ${state.playbackPreferences.equalizerPreset + 1}", style = MaterialTheme.typography.labelLarge)
                                        Text("Uses the presets exposed by this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.updatePlaybackPreferences {
                                                it.copy(equalizerPreset = ((it.equalizerPreset + 1) % 10).toShort())
                                            }
                                        },
                                    ) { Text("Next preset") }
                                }
                                Text("Bass boost", modifier = Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelLarge)
                                Slider(
                                    state = bassState,
                                    onValueChange = { bassDragging = true },
                                    onValueChangeFinished = {
                                        bassDragging = false
                                        viewModel.updatePlaybackPreferences { it.copy(bassBoost = bassState.value.toInt().toShort()) }
                                    },
                                )
                                Text("Loudness", style = MaterialTheme.typography.labelLarge)
                                Slider(
                                    state = loudnessState,
                                    onValueChange = { loudnessDragging = true },
                                    onValueChangeFinished = {
                                        loudnessDragging = false
                                        viewModel.updatePlaybackPreferences { it.copy(loudnessGainMb = loudnessState.value.toInt()) }
                                    },
                                )
                            }
                            HorizontalDivider(Modifier.padding(vertical = 16.dp))
                            Text("Playback quality", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tune decoding and transitions without changing your files.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            AppearanceSwitch(
                                "ReplayGain",
                                "Use embedded gain tags to reduce unexpectedly loud tracks.",
                                state.playbackPreferences.replayGainEnabled,
                            ) { enabled -> viewModel.updatePlaybackPreferences { it.copy(replayGainEnabled = enabled) } }
                            AppearanceSwitch(
                                "Gapless playback",
                                "Ask compatible decoders to remove silence between consecutive tracks.",
                                state.playbackPreferences.gaplessEnabled,
                            ) { enabled -> viewModel.updatePlaybackPreferences { it.copy(gaplessEnabled = enabled) } }
                            AppearanceSwitch(
                                "Battery-friendly offload",
                                "Let supported phones play audio on dedicated low-power hardware.",
                                state.playbackPreferences.offloadEnabled,
                            ) { enabled -> viewModel.updatePlaybackPreferences { it.copy(offloadEnabled = enabled) } }
                            Text(
                                if (state.playbackPreferences.crossfadeSeconds == 0) "Track transition · direct" else "Track transition · ${state.playbackPreferences.crossfadeSeconds}s fade",
                                modifier = Modifier.padding(top = 16.dp),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(listOf(0, 2, 4, 6, 8)) { seconds ->
                                    FilterChip(
                                        selected = state.playbackPreferences.crossfadeSeconds == seconds,
                                        onClick = { viewModel.updatePlaybackPreferences { it.copy(crossfadeSeconds = seconds) } },
                                        label = { Text(if (seconds == 0) "Direct" else "${seconds}s") },
                                    )
                                }
                            }
                            Text(
                                if (state.playbackPreferences.crossfadeSeconds == 0) "Play the next song without a fade."
                                else "The current song fades out before the next one starts.",
                                modifier = Modifier.padding(top = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (page == SettingsSection.TIMER) item {
                        SettingsPanel("Stop playback") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Timer, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    timerText,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            listOf(15, 30, 45, 60).forEach { minutes ->
                                OutlinedButton(onClick = { viewModel.setSleepTimer(minutes) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                    Text("$minutes min")
                                }
                            }
                            if (deadline > now) Button(onClick = { viewModel.setSleepTimer(0) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Turn off") }
                        }
                    }
                    if (page == SettingsSection.BACKUP) item {
                        SettingsPanel("Portable backup") {
                            Text(
                                "Save a copy to your phone or cloud storage. Restoring a backup replaces your current app data.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = { exportBackup.launch("SwipeTune-backup.zip") },
                                    modifier = Modifier.weight(1f),
                                ) { Text("Export") }
                                OutlinedButton(
                                    onClick = { importBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
                                    modifier = Modifier.weight(1f),
                                ) { Text("Restore") }
                            }
                            Text(
                                "Includes playlists, review decisions, listening history and settings. Audio files are excluded.",
                                modifier = Modifier.padding(top = 10.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (page == SettingsSection.ABOUT) item {
                        SettingsPanel("SwipeTune") {
                            Text(
                                "An open-source, local-first music player with an optional Review mode.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("Version ${BuildConfig.VERSION_NAME}", modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                            Text(
                                "GNU GPLv3 · Source: github.com/projectescape/swipetune · Provided without warranty.",
                                modifier = Modifier.padding(top = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://github.com/projectescape/swipetune/blob/main/PRIVACY.md"),
                                            ),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Text("Privacy policy")
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://github.com/projectescape/swipetune"),
                                            ),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("View source code")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 20.dp, bottomEnd = 28.dp, bottomStart = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .82f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

internal fun formatExpressiveTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
