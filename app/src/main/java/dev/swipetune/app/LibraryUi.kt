package dev.swipetune.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun ExpressiveLibrary(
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
internal fun EmptyLibraryResult(query: String, view: LibraryView, modifier: Modifier = Modifier, browseSongs: (() -> Unit)? = null) {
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
