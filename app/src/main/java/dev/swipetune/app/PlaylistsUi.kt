package dev.swipetune.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaylistPicker(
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
internal fun ExpressivePlaylists(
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
internal fun SmartPlaylistDetail(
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
