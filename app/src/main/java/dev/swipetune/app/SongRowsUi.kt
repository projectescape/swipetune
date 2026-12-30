package dev.swipetune.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExpressiveSongRow(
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
