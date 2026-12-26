package dev.swipetune.app

import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant)

private val panelShape = RoundedCornerShape(26.dp)
private val space = Arrangement.spacedBy(12.dp)

@Composable
internal fun ImproveLibrary(state: AppUiState, vm: MusicViewModel) {
    val tools = vm.improvements
    val ui by tools.state.collectAsStateWithLifecycle()
    if (ui.page == ImprovePage.CLOSED) return
    val songs = remember(state.songs, state.decisions) { state.visibleSongs }
    val busy = ui.busy.isNotEmpty()
    val pages = rememberSaveableStateHolder()
    Dialog(onDismissRequest = { tools.back() }, properties = DialogProperties(
        dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 8.dp, vertical = 12.dp).widthIn(max = 600.dp)
            .fillMaxWidth().fillMaxHeight(.95f).imePadding(), shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { tools.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(when (ui.page) {
                        ImprovePage.DETAILS -> "Song details"
                        ImprovePage.PAIRS -> "Find duplicates"
                        ImprovePage.BATCH -> "Review changes"
                        ImprovePage.SONGS -> when (ui.filter) {
                            SongFilter.ALL -> "All songs"
                            SongFilter.INCOMPLETE -> "Missing details"
                            SongFilter.COVER -> "Missing covers"
                            SongFilter.EDITED -> "Edited songs"
                            SongFilter.ACCEPTED -> "Check Accepted songs"
                        }
                        else -> "Improve library"
                    }, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                if (busy) {
                    val progress = ui.scan?.takeIf { ui.page == ImprovePage.PAIRS && it.total > 0 }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(progress?.let { "${it.stage} · ${it.current} of ${it.total}" } ?: ui.busy,
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = tools::cancel) { Text("Cancel") }
                    }
                    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator({ progress.current.toFloat() / progress.total }, Modifier.fillMaxWidth())
                }
                if (ui.message.isNotEmpty()) Surface(Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(ui.message, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                }
                AnimatedContent(ui.page, label = "Library tools") { page ->
                    when (page) {
                        ImprovePage.HOME -> ImprovementHome(songs, tools, state.isScanning)
                        ImprovePage.SONGS -> pages.SaveableStateProvider("songs-${ui.filter}") { SongPicker(ui, songs, state, vm) }
                        ImprovePage.PAIRS -> pages.SaveableStateProvider("pairs") { Comparisons(ui, songs, state, vm) }
                        ImprovePage.BATCH -> BatchChanges(ui, tools)
                        ImprovePage.DETAILS -> {
                            val song = state.songs.firstOrNull { it.uri == ui.uri }
                            if (song != null) SongEditor(song, state, vm, ui)
                            else Text("This song is no longer available.", Modifier.padding(20.dp))
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

private fun SongRef.incomplete() = artist.isBlank() || artist == "Unknown artist" ||
    album.isBlank() || album == "Unknown album" || title.isBlank()

@Composable
private fun ImprovementHome(songs: List<SongRef>, tools: LibraryImprovements, scanning: Boolean) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), space) {
        Surface(shape = panelShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(20.dp), space) {
                Icon(Icons.Default.GraphicEq, null, Modifier.size(36.dp))
                Text(songCount(songs.size), style = MaterialTheme.typography.headlineMedium)
                Text("Compare recordings on this device. You choose which copies stay in your library.")
                Button(onClick = tools::scan, enabled = !scanning && songs.size > 1) { Text("Find duplicates") }
            }
        }
        if (songs.isEmpty()) Note("Add music to your library to get started.")
        else {
            SettingsLink(Icons.AutoMirrored.Filled.ManageSearch, "Fix song information", "Browse your music or search for a song") {
                tools.showSongs(SongFilter.ALL)
            }
            val missing = songs.count { it.incomplete() }
            if (missing > 0) SettingsLink(Icons.Default.Edit, "Missing details", songCount(missing)) {
                tools.showSongs(SongFilter.INCOMPLETE)
            }
            SettingsLink(Icons.Default.Album, "Find missing artwork", "Check covers on this device") {
                tools.showSongs(SongFilter.COVER)
            }
            val edited = songs.count { it.edit != null }
            if (edited > 0) SettingsLink(Icons.Default.History, "Edited songs", "${songCount(edited)} · Restore original details") {
                tools.showSongs(SongFilter.EDITED)
            }
            Note("Edits stay in SwipeTune. Your audio files are unchanged.")
            var options by remember { mutableStateOf(false) }
            TextButton(onClick = { options = !options }) {
                Text("Scan options")
                Icon(if (options) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (options) {
                Note("Fingerprints of unchanged files stay on this device to speed up repeat checks.")
                TextButton(onClick = tools::clearCache) { Text("Clear cached fingerprints and tags") }
                TextButton(onClick = tools::reconsider) { Text("Review previously kept pairs again") }
            }
        }
    }
}

@Composable
private fun SongPicker(ui: ImprovementState, songs: List<SongRef>, state: AppUiState, vm: MusicViewModel) {
    var filter by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val tools = vm.improvements
    val shown = remember(songs, filter, ui.filter, ui.missingArt, state.decisions) {
        songs.filter { it.matches(filter.trim()) && when (ui.filter) {
            SongFilter.ALL -> true
            SongFilter.EDITED -> it.edit != null
            SongFilter.ACCEPTED -> state.decisions[it.uri] == ReviewDecision.KEPT
            SongFilter.INCOMPLETE -> it.incomplete()
            SongFilter.COVER -> it.uri in ui.missingArt.orEmpty()
        } }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(filter, { filter = it }, label = { Text("Search songs") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (ui.filter != SongFilter.COVER && shown.isNotEmpty()) Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { selected = if (selected.isEmpty()) shown.take(20).map { it.uri } else emptyList() }) {
                Text(if (selected.isEmpty()) "Select ${minOf(shown.size, 20)}" else "Clear selection")
            }
            if (selected.isNotEmpty()) Button(onClick = { confirm = true }) { Text("Check ${selected.size}") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (shown.isEmpty() && ui.busy.isEmpty()) item { Note(if (ui.filter == SongFilter.COVER && filter.isEmpty() && ui.missingArt != null)
                "All checked songs have covers." else if (ui.filter == SongFilter.EDITED && filter.isEmpty())
                "All original details restored." else "No matching songs.") }
            items(shown, key = { it.uri }) { song ->
                Row(Modifier.fillMaxWidth().clickable(enabled = ui.busy.isEmpty()) { tools.details(song) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = space) {
                    LibraryArtwork(song, vm, Modifier.size(48.dp), RoundedCornerShape(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (ui.filter != SongFilter.COVER) Checkbox(song.uri in selected,
                        onCheckedChange = { selected = if (it) selected + song.uri else selected - song.uri },
                        enabled = selected.size < 20 || song.uri in selected)
                    else Icon(Icons.Default.ChevronRight, null)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Check with MusicBrainz?") },
        text = { Text("Send the selected recording IDs or song titles and artists. Review every suggested change before saving. No audio is sent.") },
        confirmButton = { Button(onClick = { confirm = false; tools.suggest(songs.filter { it.uri in selected }) }) { Text("Check songs") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable
private fun BatchChanges(ui: ImprovementState, tools: LibraryImprovements) {
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Column(Modifier.fillMaxSize().padding(16.dp), space) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = space) {
            items(ui.batch, key = { it.song.uri }) { (song, _, result) ->
                val checked = song.uri in selected
                Surface(onClick = { selected = if (checked) selected - song.uri else selected + song.uri },
                    shape = panelShape, color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Note("${song.title} · ${song.artist}")
                            Text("${result.title} · ${result.artist}", style = MaterialTheme.typography.titleMedium)
                        }
                        Checkbox(checked, null)
                    }
                }
            }
            if (ui.busy.isEmpty() && ui.batch.isEmpty()) item {
                Note("No clear changes to review.")
                OutlinedButton(onClick = { tools.back() }) { Text("Check songs individually") }
            }
        }
        if (ui.batch.isNotEmpty()) Button(onClick = { tools.saveBatch(selected.toSet()) }, modifier = Modifier.fillMaxWidth(),
            enabled = selected.isNotEmpty() && ui.busy.isEmpty()) { Text("Save selected · ${selected.size}") }
    }
}

private fun AudioEvidence.description(): String {
    val encoding = when (codec) {
        "audio/mpeg" -> "MPEG audio"
        "audio/mp4a-latm" -> "AAC"
        "audio/raw" -> "PCM"
        else -> codec.removePrefix("audio/").uppercase()
    }
    return listOfNotNull(encoding.takeIf { it.isNotEmpty() },
        if (bitrate > 0) "$bitrate kbps" else null,
        if (sampleRate > 0) "${sampleRate / 1000.0} kHz" else null,
        if (channels > 0) "$channels ch" else null, formatExpressiveTime(durationMs),
        String.format(Locale.getDefault(), "%.1f MB", bytes / 1e6)).joinToString(" · ")
}

@Composable
private fun Comparisons(ui: ImprovementState, songs: List<SongRef>, state: AppUiState, vm: MusicViewModel) {
    val lookup = remember(songs) { songs.associateBy { it.uri } }
    val scan = ui.scan
    DisposableEffect(vm) { onDispose { vm.exitReviewMode() } }
    val pairs = remember(scan, lookup) { scan?.results.orEmpty().filter { it.left.uri in lookup && it.right.uri in lookup } }
    val tools = vm.improvements
    var hide by remember { mutableStateOf<SongRef?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = space) {
        if (ui.busy.isNotEmpty()) item { Note("Comparisons stay on this device. You can cancel and reuse finished checks later.") }
        else item {
            if (scan?.complete == true) {
                Text(when {
                    pairs.isEmpty() -> "No pairs left to review"
                    pairs.size == 1 -> "1 pair to review"
                    else -> "${pairs.size} pairs to review"
                }, style = MaterialTheme.typography.headlineSmall)
                if (scan.current < scan.total) Note("Showing the first 500 pairs.")
                if (scan.skipped > 0) Note("${songCount(scan.skipped)} could not be fully checked.")
                if (pairs.isNotEmpty()) Note("Compare each copy by ear. Hiding one keeps the file on your device.")
            }
            if (pairs.isEmpty()) Button(onClick = tools::scan, modifier = Modifier.padding(top = 12.dp)) { Text("Scan again") }
        }
        items(pairs, key = { it.key }) { pair ->
            Surface(shape = panelShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(16.dp), space) {
                    Text(when (pair.kind) {
                        MatchKind.EXACT -> "Identical files"
                        MatchKind.AUDIO -> "Likely same recording · ${pair.overlap}% overlap"
                        MatchKind.VERSION -> "Check the versions"
                        MatchKind.TAGS -> "Similar tags · audio unverified"
                    }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    listOf(pair.left, pair.right).forEachIndexed { index, evidence ->
                        val song = lookup.getValue(evidence.uri)
                        val playing = state.nowPlayingUri == song.uri && state.isPlaying
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = space) {
                            LibraryArtwork(song, vm, Modifier.size(44.dp), RoundedCornerShape(12.dp))
                            Text("${if (index == 0) "A" else "B"}   ${song.title}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = { tools.details(song) }, enabled = ui.busy.isEmpty()) {
                                Icon(Icons.Default.Edit, "Song details for ${song.title}")
                            }
                        }
                        Note("${song.artist} · ${song.album}\n${song.folderName} / ${song.fileName}")
                        Note(evidence.description())
                        if (song.uri == state.nowPlayingUri && song.durationMs > 0) {
                            val actual by vm.positionMs.collectAsStateWithLifecycle()
                            var scrub by remember { mutableStateOf<Float?>(null) }
                            Slider(value = scrub ?: (actual.toFloat() / song.durationMs).coerceIn(0f, 1f),
                                onValueChange = { scrub = it }, onValueChangeFinished = {
                                    scrub?.let { vm.seekTo((it * song.durationMs).toLong()) }
                                    scrub = null
                                })
                        }
                        if (pair.recommended == song.uri) Text("Suggested for its encoding", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            FilledTonalButton(onClick = {
                                if (song.uri == state.nowPlayingUri) vm.togglePlayPause()
                                else {
                                    val align = if (state.nowPlayingUri == pair.left.uri || state.nowPlayingUri == pair.right.uri)
                                        vm.positionMs.value else 0L
                                    vm.enterReviewMode()
                                    vm.playReviewSong(song)
                                    if (align > 0) vm.seekTo(align.coerceAtMost((song.durationMs - 1000).coerceAtLeast(0)))
                                }
                            }) {
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                                Text(if (playing) "Pause" else "Listen")
                            }
                            TextButton(onClick = { hide = song }) { Text("Hide this copy") }
                        }
                    }
                    OutlinedButton(onClick = { tools.dismiss(pair) }, modifier = Modifier.fillMaxWidth()) { Text("Keep both") }
                }
            }
        }
    }
    hide?.let { song ->
        AlertDialog(onDismissRequest = { hide = null }, title = { Text("Hide this copy?") },
            text = { Text("${song.fileName} will move to Rejected and disappear from normal playback. You can restore it there. No files will be deleted.") },
            confirmButton = { Button(onClick = { hide = null; vm.setReviewDecision(song, ReviewDecision.REJECTED) }) { Text("Move to Rejected") } },
            dismissButton = { TextButton(onClick = { hide = null }) { Text("Cancel") } })
    }
}

@Composable
private fun SongEditor(song: SongRef, state: AppUiState, vm: MusicViewModel, ui: ImprovementState) {
    val tools = vm.improvements
    val enabled = ui.busy.isEmpty()
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    var title by rememberSaveable(song.uri) { mutableStateOf(song.title) }
    var artist by rememberSaveable(song.uri) { mutableStateOf(song.artist) }
    var album by rememberSaveable(song.uri) { mutableStateOf(song.album) }
    var track by rememberSaveable(song.uri) { mutableStateOf(song.trackNumber.takeIf { it > 0 }?.toString().orEmpty()) }
    var disc by rememberSaveable(song.uri) { mutableStateOf(song.discNumber.takeIf { it > 0 }?.toString().orEmpty()) }
    var useCover by rememberSaveable(song.uri) { mutableStateOf(false) }
    var position by rememberSaveable(song.uri) { mutableIntStateOf(-1) }
    var showRecordings by rememberSaveable(song.uri) { mutableStateOf(false) }
    var showEditions by rememberSaveable(song.uri) { mutableStateOf(false) }
    var originalAlbum by rememberSaveable(song.uri) { mutableStateOf(song.album) }
    var originalTrack by rememberSaveable(song.uri) { mutableStateOf(track) }
    var originalDisc by rememberSaveable(song.uri) { mutableStateOf(disc) }
    fun clearEdition() {
        if (position >= 0) {
            album = originalAlbum
            track = originalTrack
            disc = originalDisc
        }
        useCover = false
        position = -1
    }
    val accepted = state.decisions[song.uri] == ReviewDecision.KEPT
    val edition = ui.positions.getOrNull(position)
    val tags = ui.tags
    val identity = song.identity(tags)
    val changed = title.trim() != song.title.trim() || artist.trim() != song.artist.trim() || album.trim() != song.album.trim() ||
        (track.toIntOrNull() ?: 0) != song.trackNumber || (disc.toIntOrNull() ?: 0) != song.discNumber ||
        (ui.preview != null && useCover) || ui.selected?.let { it.id != song.edit?.recording || it.isrcs != song.edit.isrcs } == true
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    var showResults by remember { mutableStateOf(false) }
    LaunchedEffect(ui.positions) {
        if (ui.positions.isNotEmpty()) showEditions = false
    }
    var showSearch by rememberSaveable(song.uri) { mutableStateOf(false) }
    LaunchedEffect(showResults, ui.busy) {
        if (enabled && showResults) {
            if (ui.results.isNotEmpty() || ui.positions.isNotEmpty()) {
                showSearch = false
                if (state.expressiveMotion) scroll.animateScrollToItem(1) else scroll.scrollToItem(1)
            }
            showResults = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(16.dp), verticalArrangement = space) {
            item {
                Column(verticalArrangement = space) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = space) {
                        LibraryArtwork(song, vm, Modifier.size(72.dp), RoundedCornerShape(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.titleMedium)
                            Note("${song.artist} · ${song.album}")
                        }
                    }
                    Note("${song.folderName} / ${song.fileName}")
                    tags?.let { Note(it.description()) }
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(artist, { artist = it }, Modifier.fillMaxWidth(), label = { Text("Artist") }, singleLine = true)
                    OutlinedTextField(album, { album = it }, Modifier.fillMaxWidth(), label = { Text("Album") }, singleLine = true)
                    Row(horizontalArrangement = space) {
                        OutlinedTextField(track, { if (it.length <= 4 && it.all(Char::isDigit)) track = it },
                            Modifier.weight(1f), label = { Text("Track") }, singleLine = true)
                        OutlinedTextField(disc, { if (it.length <= 4 && it.all(Char::isDigit)) disc = it },
                            Modifier.weight(1f), label = { Text("Disc") }, singleLine = true)
                    }
                    if (accepted && !changed && ui.selected == null) {
                        TextButton(onClick = { context.matchOnSpotify(song) }, enabled = enabled) { Text("Match in Spotify") }
                    }
                    if (song.edit != null) TextButton(onClick = { tools.restore(song) }, enabled = enabled) { Text("Restore original details") }
                    if (ui.results.isNotEmpty()) TextButton(onClick = { showSearch = !showSearch }, enabled = enabled) {
                        Icon(Icons.Default.Search, null)
                        Text(if (showSearch) "Hide search" else "Identify again", Modifier.padding(start = 8.dp))
                    }
                    if (ui.results.isEmpty() || showSearch) {
                        HorizontalDivider()
                        Text("Identify song", style = MaterialTheme.typography.titleLarge)
                        Note("Search MusicBrainz by title and artist. Album previews come from Cover Art Archive.")
                        if (identity.isrcs.isNotEmpty()) Note("ISRC · ${identity.isrcs.joinToString()}")
                        if (identity.recordings.isNotEmpty() || identity.isrcs.isNotEmpty()) {
                            FilledTonalButton(onClick = { showResults = true; clearEdition(); tools.byIds(song) },
                                enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Look up recording ID") }
                        }
                        OutlinedButton(onClick = { showResults = true; clearEdition(); tools.search(title, artist) },
                            enabled = enabled && title.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Search MusicBrainz") }
                        if (BuildConfig.ACOUSTID_CLIENT.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Identify by sound", style = MaterialTheme.typography.titleMedium)
                            Note("AcoustID receives a fingerprint and duration. MusicBrainz checks versions. Audio stays here.")
                            if (ui.linked) {
                                FilledTonalButton(onClick = { showResults = true; clearEdition(); tools.byAudio(song) },
                                    enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.GraphicEq, null, Modifier.size(20.dp))
                                    Text("Send fingerprint", Modifier.padding(start = 8.dp))
                                }
                                TextButton(onClick = tools::disconnect, enabled = enabled) { Text("Disconnect AcoustID") }
                            } else if (ui.link == null) {
                                Button(onClick = tools::link, enabled = enabled) { Text("Connect AcoustID") }
                            }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = space) {
                    val selected = ui.selected
                    if (selected != null) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = space) {
                                OnlineCover(selected.exampleAlbum(song.album), tools)
                                Column(Modifier.weight(1f)) {
                                    Text("Selected recording", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(selected.title, style = MaterialTheme.typography.titleMedium)
                                    Note(selected.artist)
                                    val version = listOf(if (selected.duration > 0) formatExpressiveTime(selected.duration) else "", selected.note)
                                        .filter(String::isNotBlank).joinToString(" · ")
                                    if (version.isNotBlank()) Text(version, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (ui.results.size > 1) TextButton(onClick = {
                            showRecordings = !showRecordings
                            showResults = true
                        }, enabled = enabled) {
                            Text(if (showRecordings) "Keep this recording" else "Compare recordings")
                        }
                        if (!showRecordings && ui.positions.isEmpty() && (ui.editions.isEmpty() || !showEditions)) FilledTonalButton(
                            onClick = { showResults = true; showEditions = true; showRecordings = false; tools.editions(selected.id, album) },
                            enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Find album and cover") }
                    }
                    if (!showRecordings && ui.positions.isNotEmpty()) {
                        Text(ui.positions.first().detail, style = MaterialTheme.typography.labelLarge)
                        if (edition == null) Note("Tap a track to use this album and track number.")
                        ui.positions.forEachIndexed { index, value ->
                            FilterChip(position == index, onClick = {
                                if (position < 0) { originalAlbum = album; originalTrack = track; originalDisc = disc }
                                position = index
                                album = value.title
                                disc = value.disc.toString()
                                track = value.track.toString()
                            }, enabled = enabled, label = { Text("${value.title} · Disc ${value.disc} · Track ${value.track}") })
                        }
                        TextButton(onClick = { showEditions = !showEditions; showRecordings = false }, enabled = enabled) {
                            Text(if (showEditions) "Hide editions" else "Other editions")
                        }
                    }
                    if (edition != null && !showRecordings) {
                        if (ui.preview != null) {
                            Image(ui.preview.asImageBitmap(), "Selected cover", Modifier.size(156.dp).align(Alignment.CenterHorizontally))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(useCover, { useCover = it })
                                Note("Use this cover from Cover Art Archive")
                            }
                        } else OutlinedButton(onClick = { useCover = false; showResults = true; tools.preview(edition) }, enabled = enabled) {
                            Text("Preview edition cover")
                        }
                    }
                    if (selected != null && !showRecordings && (!showEditions || ui.editions.isEmpty())) {
                        if (accepted) {
                            OutlinedButton(onClick = { context.matchOnSpotify(song, selected) }, enabled = enabled,
                                modifier = Modifier.fillMaxWidth()) { Text("Find this recording on Spotify") }
                            Note(if (selected.isrcs.isNotEmpty()) "Search by ISRC without saving these edits."
                                else "Search by title and artist without saving these edits.")
                        } else if (state.decisions[song.uri] == null) {
                            TextButton(onClick = { vm.setReviewDecision(song, ReviewDecision.KEPT) }, enabled = enabled) {
                                Text("Keep in Accepted")
                            }
                            Note("Accepted songs can be matched in Spotify or added to a playlist.")
                        }
                    }
                }
            }
            if (ui.editions.isNotEmpty() && showEditions && !showRecordings) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Choose an edition", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (ui.positions.isEmpty()) TextButton(onClick = { showEditions = false }, enabled = enabled) { Text("Not now") }
                    }
                }
                items(ui.editions, key = { "edition-" + it.id }) { choice ->
                    ChoiceRow(choice.title, choice.detail, enabled, CoverSource(choice.id, choice.title), tools) {
                        clearEdition()
                        showResults = true
                        tools.selectEdition(choice, ui.selected!!.id)
                    }
                }
            }
            if (ui.results.isNotEmpty() && (ui.selected == null || showRecordings)) {
                item {
                    Text("Choose a recording", style = MaterialTheme.typography.titleMedium)
                    Note(if (ui.enriching) "Checking versions on MusicBrainz…" else "Covers show example albums. Choose an edition for exact artwork.")
                }
                items(ui.results, key = { "recording-" + it.id }) { r ->
                    val art = r.exampleAlbum(song.album)
                    val detail = listOf(r.artist, if (r.duration > 0) formatExpressiveTime(r.duration) else "", r.note)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    ChoiceRow(r.title, detail, enabled, art, tools, art?.title) {
                        clearEdition()
                        showRecordings = false
                        showResults = true
                        title = r.title
                        if (r.artist.isNotBlank()) artist = r.artist
                        tools.select(r)
                    }
                }
            }
        }
        if (changed || ui.link != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                // The progress row shrinks the list. Keep the next action visible even on small screens.
                if (ui.link != null) {
                    AcoustIdApproval(ui.link.code, handler::openUri)
                } else {
                    val summary = listOf(title.trim(), artist.trim(), album.trim().takeUnless { it == title.trim() }.orEmpty(),
                        if (disc.isNotBlank()) "Disc $disc" else "", if (track.isNotBlank()) "Track $track" else "")
                    Text(summary.filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Button(onClick = { tools.save(song, title, artist, album, track.toIntOrNull() ?: 0, disc.toIntOrNull() ?: 0, edition, useCover) },
                        enabled = enabled && title.isNotBlank() && changed && tags != null && !state.isScanning &&
                            (ui.preview == null || edition != null), modifier = Modifier.fillMaxWidth()) { Text("Save in SwipeTune") }
                }
            }
        }
    }
}

@Composable
internal fun AcoustIdApproval(code: String, openUri: (String) -> Unit) {
    var needsBrowser by remember(code) { mutableStateOf(false) }
    Note(if (needsBrowser) "Enter this code at acoustid.org/link on another device."
        else "Approve the code on AcoustID, then return here.")
    Button(onClick = {
        try {
            openUri("https://acoustid.org/link?code=" + Uri.encode(code))
        } catch (_: IllegalArgumentException) {
            needsBrowser = true
        }
    }, modifier = Modifier.fillMaxWidth()) { Text("Approve code $code") }
}

@Composable
private fun OnlineCover(source: CoverSource?, tools: LibraryImprovements) {
    val cover by produceState<android.graphics.Bitmap?>(null, source) {
        value = null
        if (source != null) value = tools.thumbnail(source)
    }
    Box(Modifier.size(62.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center) {
        cover?.let { Image(it.asImageBitmap(), "Cover for ${source?.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Icon(Icons.Default.Album, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun ChoiceRow(title: String, detail: String, enabled: Boolean, art: CoverSource?, tools: LibraryImprovements,
                      album: String? = null, click: () -> Unit) {
    Surface(onClick = click, enabled = enabled, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            OnlineCover(art, tools)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (detail.isNotBlank()) Note(detail)
                if (album != null && album != title) Text(album, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}
