package dev.swipetune.app

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun AlbumGrid(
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
internal fun LibraryCollections(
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
internal fun RelatedMusicSheet(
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
internal fun CollectionDetail(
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
