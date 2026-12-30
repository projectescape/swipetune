package dev.swipetune.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.net.URL
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A browser callback can deliver an OAuth URL, never a local song or a search request.
class SpotifyCallbackActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val redirect = Uri.parse(SPOTIFY_REDIRECT)
        intent.data?.takeIf { it.scheme == redirect.scheme && it.host == redirect.host && it.path == redirect.path }
            ?.let { startActivity(Intent(this, SpotifyActivity::class.java).setData(it)) }
        finish()
    }
}

internal fun android.content.Context.matchOnSpotify(song: SongRef, recording: MusicRecording? = null) {
    startActivity(Intent(this, SpotifyActivity::class.java).apply {
        putExtra(SpotifyActivity.OPEN_ACCEPTED, true)
        putExtra(SpotifyActivity.MATCH_URI, song.uri)
        if (recording != null) {
            putExtra("recording", recording.id)
            putExtra("title", recording.title)
            putExtra("artist", recording.artist)
            putExtra("isrcs", recording.isrcs.take(3).toTypedArray())
        }
    })
}

class SpotifyActivity : ComponentActivity() {
    companion object {
        const val OPEN_ACCEPTED = "dev.swipetune.OPEN_ACCEPTED"
        const val MATCH_URI = "dev.swipetune.MATCH_URI"
    }
    private val spotify by viewModels<SpotifyViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val direct = intent.getStringExtra(MATCH_URI)
        val choice = mbid(intent.getStringExtra("recording"))?.let { id ->
            MusicRecording(id, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("artist").orEmpty(),
                0L, "", intent.getStringArrayExtra("isrcs")?.mapNotNull(::isrc).orEmpty())
        }
        setContent {
            val state by spotify.state.collectAsStateWithLifecycle()
            var requested by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(state.connected, state.busy) {
                if (direct != null && !requested && state.connected && !state.busy) {
                    requested = true
                    val song = state.accepted.firstOrNull { it.uri == direct }
                    if (song == null) spotify.error("This song is no longer in Accepted. Check your library.")
                    else spotify.search(song, choice = choice)
                }
            }
            ExpressiveSwipeTuneTheme(state.themeMode, state.dynamicColor) {
                val start = if (intent.getBooleanExtra(OPEN_ACCEPTED, false)) "export" else "home"
                SpotifyScreen(state, spotify, onClose = { finish() }, initialPage = start,
                    direct = direct != null, openingSong = direct?.takeUnless { requested })
            }
        }
        intent.data?.let { spotify.callback(it); intent.data = null }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { spotify.callback(it); intent.data = null }
    }
}

@Composable
internal fun SpotifyScreen(state: SpotifyUiState, vm: SpotifyViewModel, onClose: () -> Unit, initialPage: String = "home",
                           direct: Boolean = false, openingSong: String? = null) {
    val covers = remember(state.accountId) { SpotifyArtwork() }
    CompositionLocalProvider(LocalSpotifyArtwork provides covers) {
        SpotifyContent(state, vm, onClose, initialPage, direct, openingSong)
    }
}

@Composable
private fun SpotifyContent(state: SpotifyUiState, vm: SpotifyViewModel, onClose: () -> Unit, initialPage: String,
                           direct: Boolean, openingSong: String?) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var source by rememberSaveable { mutableStateOf(SPOTIFY_LIKED) }
    var targets by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var remove by rememberSaveable { mutableStateOf(false) }
    var draftUri by rememberSaveable { mutableStateOf<String?>(null) }
    var receipt by remember { mutableStateOf<String?>(null) }
    var previous by remember { mutableStateOf(state.session?.last) }
    var previousAccount by remember { mutableStateOf(state.accountId) }
    var exported by remember { mutableStateOf(state.exported) }
    LaunchedEffect(state.session?.last, state.exported, state.accountId) {
        val last = state.session?.last
        if (last != null && previous != last && page in listOf("sort", "draft", "later")) {
            receipt = last.summary()
        } else if (state.exported.size > exported.size && page == "export" && state.accountId == previousAccount && previousAccount.isNotEmpty()) {
            receipt = "Match saved to Liked Songs"
        } else receipt = null
        previousAccount = state.accountId
        previous = last
        exported = state.exported
        if (receipt != null) {
            kotlinx.coroutines.delay(2500)
            receipt = null
        }
    }
    val pages = rememberSaveableStateHolder()
    val session = state.session
    val enabled = !state.busy
    val pending = session?.pending
    val sourceName = if (source == SPOTIFY_MATCHED) MATCHED_TITLE else state.playlists.find { it.id == source }?.name ?: "Liked Songs"
    var fromMatches by rememberSaveable { mutableStateOf(false) }
    val startCollection = {
        fromMatches = false
        source = SPOTIFY_LIKED
        remove = false
        targets = emptyList()
        page = "source"
    }
    val onBack: () -> Unit = {
        if (state.loadingSource) vm.cancelSourceLoad()
        val matching = page == "export" && state.matchSong != null
        vm.clearMatches()
        when {
            matching && direct -> onClose()
            matching -> Unit
            page == "home" || (page == "export" && initialPage == "export") -> onClose()
            page == "destinations" -> page = if (fromMatches) "export" else "source"
            page == "sort" && fromMatches -> { fromMatches = false; page = "export" }
            page == "draft" && pending == null -> page = "later"
            else -> page = "home"
        }
    }
    BackHandler(onBack = onBack)
    var showAccount by remember { mutableStateOf(false) }
    var disconnect by rememberSaveable { mutableStateOf(false) }
    if (disconnect) AlertDialog(
        onDismissRequest = { disconnect = false },
        title = { Text("Disconnect Spotify?") },
        text = { Text(if (state.connected)
            "Remove this account’s sign-in, saved matches, sorting progress and Listen later picks from this device? Your Spotify playlists and local songs stay unchanged."
        else "Reset all local Spotify sign-ins, matches, progress and Listen later picks? Your Spotify playlists and local songs stay unchanged.") },
        confirmButton = { TextButton(enabled = enabled, onClick = { disconnect = false; vm.disconnect() }) { Text("Disconnect") } },
        dismissButton = { TextButton(onClick = { disconnect = false }) { Text("Cancel") } },
    )
    var openAfterLogin by rememberSaveable { mutableStateOf(initialPage == "export") }
    LaunchedEffect(state.connected, state.busy) {
        if (state.connected && openAfterLogin) {
            page = "export"
            openAfterLogin = false
        } else if (!state.connected && !state.busy) {
            page = "home"
            source = SPOTIFY_LIKED
            targets = emptyList()
            remove = false
            draftUri = null
        }
    }
    val title = when (page) {
        "source" -> "Choose a source"
        "destinations" -> "Choose playlists"
        "sort" -> session?.sourceName ?: "Sort songs"
        "draft", "later" -> "Listen later"
        "export" -> if (state.matchSong == null && openingSong == null) "Accepted songs" else "Match in Spotify"
        else -> "Spotify"
    }
    val subtitle = when {
        state.busy -> state.status
        receipt != null -> receipt.orEmpty()
        page == "sort" && session != null -> "${session.cursor} of ${session.tracks.size} reviewed" +
            if (session.removeFromSource) " · Move on add" else ""
        page == "draft" || page == "later" -> "Saved on this device"
        page == "export" && state.accepted.isNotEmpty() -> "${state.accepted.count { it.uri in state.exported }} of ${state.accepted.size} matched"
        page == "destinations" -> "From $sourceName"
        state.connected -> state.accountName
        else -> "Organize your playlists"
    }
    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (page == "home" && state.connected) {
                        IconButton(onClick = vm::refresh, enabled = enabled) { Icon(Icons.Default.Refresh, "Refresh playlists") }
                        Box {
                            IconButton(onClick = { showAccount = true }) { Icon(Icons.Default.MoreVert, "Spotify account options") }
                            DropdownMenu(showAccount, { showAccount = false }) {
                                DropdownMenuItem(text = { Text("Disconnect Spotify") }, enabled = enabled,
                                    onClick = { showAccount = false; disconnect = true })
                            }
                        }
                    } else if (state.loadingSource) {
                        TextButton(onClick = vm::cancelSourceLoad) { Text("Cancel") }
                    } else if (page == "sort" && pending == null) {
                        IconButton(onClick = vm::refreshSource, enabled = enabled) { Icon(Icons.Default.Refresh, "Refresh unreviewed songs") }
                    }
                }
                Box(Modifier.fillMaxWidth().height(4.dp)) {
                    if (state.progress != null) LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
                    else if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (page == "sort" && session != null) LinearProgressIndicator(
                        progress = { session.cursor.toFloat() / session.tracks.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                }
                state.error?.let { message ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                            Row {
                                if (!state.connected) TextButton(onClick = vm::refresh) { Text("Retry") }
                                TextButton(onClick = vm::clearError) { Text("Dismiss") }
                            }
                        }
                    }
                }
                AnimatedContent(page, modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val back = targetState == "home" || (initialState == "draft" && targetState == "later") ||
                            (initialState == "destinations" && targetState == "source")
                        val direction = if (back) -1 else 1
                        if (!state.motion) fadeIn(tween(80)) togetherWith fadeOut(tween(80))
                        else (fadeIn(tween(180)) + slideInHorizontally(tween(260)) { direction * it / 7 }) togetherWith
                            (fadeOut(tween(110)) + slideOutHorizontally(tween(180)) { -direction * it / 8 })
                    },
                    label = "Spotify page") { shown ->
                    if (shown == "draft" || shown == "sort") DisposableEffect(shown) {
                        onDispose { pages.removeState(shown) }
                    }
                    pages.SaveableStateProvider(shown) {
                        when (shown) {
                            "home" -> SpotifyHome(state, vm, reset = { disconnect = true },
                                start = startCollection,
                                resume = {
                                    fromMatches = false
                                    val interrupted = pending?.decision?.takeIf { it.fromLater }
                                    draftUri = interrupted?.uri
                                    page = if (interrupted != null) "draft" else "sort"
                                },
                                later = { page = "later" }, export = { page = "export" })
                            "source", "destinations" -> PlaylistSetup(
                                state, vm, shown == "source", source, targets, remove,
                                selectSource = { source = it; remove = false; targets = targets - it },
                                selectTargets = { targets = it }, onRemove = { remove = it },
                                next = {
                                    if (shown == "source") page = "destinations"
                                    else vm.start(source, sourceName, state.playlists.filter { it.owned && it.id in targets }, remove) {
                                        if (page == "destinations") page = "sort"
                                    }
                            })
                            "later" -> if (session != null) LaterList(session, state, vm,
                                resume = { page = "sort" }, start = startCollection) { draftUri = it; page = "draft" }
                            "sort", "draft" -> if (session != null) SortingScreen(
                                state, session, vm, if (shown == "draft") draftUri else null,
                                openLater = { page = "later" }, home = { fromMatches = false; page = "home" },
                                start = startCollection, openMatches = { fromMatches = false; page = "export" })
                            "export" -> if (openingSong != null && state.matchSong == null) {
                                val local = state.accepted.firstOrNull { it.uri == openingSong }
                                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                                    Text(local?.title?.trim() ?: "Opening song…", style = MaterialTheme.typography.titleLarge)
                                    local?.let { Text(it.artist) }
                                }
                            } else ExportSongs(state, vm) {
                                fromMatches = true
                                source = SPOTIFY_MATCHED
                                targets = emptyList()
                                remove = false
                                if (session?.sourceId == SPOTIFY_MATCHED || session?.paused?.any { it.sourceId == SPOTIFY_MATCHED } == true) {
                                    vm.continueMatches { if (page == "export") page = "sort" }
                                } else page = "destinations"
                            }
                        }
                    }
                }
            }
        }
    }
}

private val listPadding = PaddingValues(16.dp, 12.dp, 16.dp, 24.dp)

@Composable
private fun SpotifyHome(state: SpotifyUiState, vm: SpotifyViewModel, reset: () -> Unit, start: () -> Unit, resume: () -> Unit,
    later: () -> Unit, export: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = state.session
    val enabled = !state.busy
    val ready = enabled && session?.pending == null
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!state.connected) {
            item {
                Text("Sort your music", style = MaterialTheme.typography.headlineMedium)
                Text("Start with Liked Songs or a playlist. Add a song to several playlists, or save it for another listen.", Modifier.padding(top = 8.dp))
                Button(enabled = enabled, modifier = Modifier.padding(top = 16.dp), onClick = {
                        scope.launch {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, vm.authorizationUri())) }
                                .onFailure { vm.error(it.message ?: "No browser is available to connect Spotify.") }
                        }
                }) { Text("Connect Spotify") }
            }
            item {
                Text("Sign in with Spotify using an account invited to this preview. Your connection and sorting progress stay on this device.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.error != null) TextButton(enabled = enabled, onClick = reset) { Text("Reset Spotify connection") }
            }
        } else {
            if (session != null) {
                item {
                    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            val current = session.current.takeIf { session.pending == null }
                            Column {
                                Text(if (session.pending?.decision?.fromLater == true) "Listen later" else session.sourceName,
                                    style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (session.pending != null) "One change needs your attention" else "${session.cursor} of ${session.tracks.size} reviewed",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            LinearProgressIndicator(progress = { session.cursor.toFloat() / session.tracks.size.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth())
                            if (current != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                SpotifyCover(current, Modifier.size(72.dp))
                                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                    Text("Up next", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(current.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(current.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Button(onClick = resume, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                                Text(when { session.pending != null -> "Review change"; session.current == null -> "View results"; else -> "Resume sorting" })
                            }
                        }
                    }
                }
                item {
                    MusicRow("Listen later · ${session.later.size}",
                        if (session.later.isEmpty()) "Swipe left to save a song and your playlist picks"
                        else "Revisit songs and your playlist picks", ready, Icons.Default.Schedule, later)
                }
                items(session.paused, key = { it.deck }) { bookmark ->
                    MusicRow(bookmark.sourceName, "Resume · ${bookmark.cursor} of ${bookmark.total} reviewed",
                        ready, Icons.AutoMirrored.Filled.QueueMusic) {
                        vm.resumeSource(bookmark, resume)
                    }
                }
            } else item {
                Text("Sort your music", style = MaterialTheme.typography.headlineMedium)
                Text("Choose Liked Songs or a playlist. You can add a song to several playlists or save it for another listen.", Modifier.padding(top = 8.dp))
            }
            item {
                if (session == null) {
                    Button(enabled = ready, onClick = start, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text("Sort a collection")
                    }
                } else {
                    OutlinedButton(enabled = ready, onClick = start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                        Text("Start another collection", Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (state.accepted.isNotEmpty()) item {
                val left = state.accepted.count { it.uri !in state.exported }
                MusicRow("Accepted songs · ${state.accepted.size}", when {
                        left == 0 -> "View matches and sort into playlists"
                        else -> "$left left to match with Spotify"
                }, enabled, Icons.Default.Check, export)
            }
            item {
                Text("Play uses your active Spotify Premium device. You can also open any song in Spotify.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MusicRow(
    title: String, detail: String, enabled: Boolean, icon: ImageVector? = null, onClick: () -> Unit,
) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.padding(end = 14.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun PlaylistSetup(
    state: SpotifyUiState, vm: SpotifyViewModel, pickingSource: Boolean, source: String, targets: List<String>, remove: Boolean,
    selectSource: (String) -> Unit, selectTargets: (List<String>) -> Unit, onRemove: (Boolean) -> Unit, next: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var create by rememberSaveable { mutableStateOf(false) }
    var restart by rememberSaveable { mutableStateOf(false) }
    val enabled = !state.busy
    val sourceEntry = state.playlists.find { it.id == source }
    val lists = state.playlists.filter { (pickingSource || (it.owned && it.id != source)) && it.name.contains(query.trim(), true) }
    val selected = state.playlists.count { it.id in targets && it.owned && it.id != source }
    val current = state.session
    val hasProgress = current != null && ((current.sourceId == source && current.current != null) || current.paused.any { it.sourceId == source })
    val matches = remember(state.accepted, state.confirmed) { state.confirmed.tracksFor(state.accepted) }
    val showMatches = matches.isNotEmpty() && MATCHED_TITLE.contains(query.trim(), true)
    Column(Modifier.fillMaxSize()) {
        SearchField(query, { query = it }, if (pickingSource) "Find a playlist" else "Find a destination")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pickingSource && "Liked Songs".contains(query.trim(), true)) item {
                PlaylistChoice("Liked Songs", "All your saved Spotify songs", source == SPOTIFY_LIKED, enabled, single = true) {
                    selectSource(SPOTIFY_LIKED)
                }
            }
            if (pickingSource && showMatches) item {
                PlaylistChoice(MATCHED_TITLE, "${songCount(matches.size)} confirmed from Review", source == SPOTIFY_MATCHED, enabled, single = true) {
                    selectSource(SPOTIFY_MATCHED)
                }
            }
            if (!pickingSource) item {
                Text("Pick shortcuts for sorting. You’ll choose where each song goes as you listen.", style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = enabled, onClick = { create = true }) {
                    Icon(Icons.Default.Add, null)
                    Text("New playlist")
                }
            }
            items(lists, key = { it.id }) { p ->
                PlaylistChoice(p.name, if (p.owned) "" else "Collaborative playlist",
                    if (pickingSource) source == p.id else p.id in targets, enabled, single = pickingSource) {
                    if (pickingSource) selectSource(p.id)
                    else selectTargets(if (p.id in targets) targets - p.id else targets + p.id)
                }
            }
            if (lists.isEmpty() && (!pickingSource || (!showMatches && !"Liked Songs".contains(query.trim(), true)))) item {
                Text(if (query.isBlank()) "Create a private playlist to get started." else "No matching playlists")
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                if (pickingSource) {
                    Text(if (source == SPOTIFY_MATCHED) MATCHED_TITLE else sourceEntry?.name ?: "Liked Songs",
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                } else if (sourceEntry?.owned == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Remove after adding", style = MaterialTheme.typography.titleMedium)
                            Text(if (remove) "Remove from the source after every addition succeeds. Later and Skip keep the original."
                                else "Keep the original in the source playlist.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = remove, onCheckedChange = onRemove, enabled = enabled)
                    }
                }
                Button(enabled = enabled && (sourceEntry != null || source == SPOTIFY_LIKED || (source == SPOTIFY_MATCHED && matches.isNotEmpty()))
                    && (pickingSource || selected > 0),
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp),
                    onClick = { if (!pickingSource && hasProgress) restart = true else next() }) {
                    Text(if (pickingSource) "Choose destinations" else "Start sorting · $selected")
                }
            }
        }
    }
    if (create) CreatePlaylist(vm, state, { create = false }) { id ->
        selectTargets(targets + id)
        query = ""
        create = false
    }
    if (restart) AlertDialog(onDismissRequest = { restart = false }, title = { Text("Restart this collection?") },
        text = { Text("This reshuffles the songs and resets your place in this collection. Listen later and other collections stay saved.") },
        confirmButton = { TextButton(onClick = { restart = false; next() }) { Text("Restart") } },
        dismissButton = { TextButton(onClick = { restart = false }) { Text("Cancel") } })
}

@Composable
private fun CreatePlaylist(vm: SpotifyViewModel, state: SpotifyUiState, dismiss: () -> Unit, created: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = { if (!state.busy) dismiss() }, title = { Text("New private playlist") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(100) }, enabled = !state.busy, label = { Text("Playlist name") }, singleLine = true)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !state.busy && name.isNotBlank(), onClick = { vm.createPlaylist(name, created) }) { Text("Create playlist") } },
        dismissButton = { TextButton(enabled = !state.busy, onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun SearchField(query: String, change: (String) -> Unit, label: String) {
    OutlinedTextField(query, change, label = { Text(label) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true,
        shape = RoundedCornerShape(20.dp), leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { change("") }) { Icon(Icons.Default.Close, "Clear search") }
    }))
}

@Composable
private fun LaterList(session: SpotifySession, state: SpotifyUiState, vm: SpotifyViewModel,
    resume: () -> Unit, start: () -> Unit, select: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val names = remember(state.playlists) { state.playlists.associate { it.id to it.name } }
    val visible = remember(session.later, names, query) {
        val term = query.trim()
        session.later.filter { draft ->
            listOf(draft.track.title, draft.track.artist, draft.sourceName).any { it.contains(term, true) } ||
                draft.candidates.any { names[it]?.contains(term, true) == true }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (session.later.isNotEmpty()) SearchField(query, { query = it }, "Find songs, artists or playlists")
        LazyColumn(Modifier.weight(1f), contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session.later.isNotEmpty()) item {
                Text("Playlist picks are saved here until you add the song in Spotify.")
            }
            items(visible, key = { it.track.uri }) { d ->
                val suggestions = d.candidates.mapNotNull(names::get).joinToString(" · ")
                MusicRow(d.track.title, "${d.track.artist} · ${d.sourceName}\n" + suggestions.ifBlank { "Choose playlists" },
                    !state.busy) { select(d.track.uri) }
            }
            if (session.later.isEmpty()) item {
                Text(if (session.last?.fromLater == true) "You’re all caught up" else "No songs waiting", style = MaterialTheme.typography.headlineSmall)
                Text("While sorting, pick any playlists you have in mind and swipe left. You can listen again and decide here.",
                    modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = if (session.current != null) resume else start, enabled = !state.busy,
                    modifier = Modifier.padding(top = 16.dp)) {
                    Text(if (session.current != null) "Resume sorting" else "Sort another collection")
                }
            } else if (visible.isEmpty()) item { Text("No matching songs") }
        }
        if (session.last?.fromLater == true) UndoButton(vm, !state.busy)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortingScreen(
    state: SpotifyUiState, session: SpotifySession, vm: SpotifyViewModel, laterUri: String?, openLater: () -> Unit, home: () -> Unit,
    start: () -> Unit, openMatches: () -> Unit,
) {
    val fromLater = laterUri != null
    val draft = session.later.find { it.track.uri == laterUri }
    val song = if (fromLater) draft?.track else session.current
    val enabled = !state.busy
    val pending = session.pending
    val options = state.playlists.filter { it.owned && (fromLater || it.id != session.sourceId) }
    val shortcuts = session.destinations.map { it.id }
    var chosen by rememberSaveable(session.deck, song?.uri, fromLater) {
        mutableStateOf(draft?.candidates ?: if (shortcuts.size == 1) shortcuts else emptyList())
    }
    val selected = chosen.filter { id -> options.any { it.id == id } }.toSet()
    val chips = options.filter { it.id in shortcuts || it.id in selected }
    val scroll = rememberLazyListState()
    LaunchedEffect(song?.uri, session.note) { scroll.scrollToItem(0) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val add = { if (selected.isEmpty()) showAll = true else vm.decide(selected, false, laterUri, onDone = { if (fromLater) openLater() }) }
    val save = { vm.decide(selected, true, laterUri, onDone = { if (fromLater) openLater() }) }
    val last = session.last
    val canUndo = last != null && last.fromLater == fromLater && (!fromLater || last.uri == laterUri)
    if (pending != null) {
        PendingChanges(pending, state, vm)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxActionsHeight = maxHeight * .56f
        val compact = maxHeight < 380.dp
        val sideBySide = compact && maxWidth >= 520.dp
        val card: @Composable (Modifier) -> Unit = { modifier ->
            BoxWithConstraints(modifier) {
                val artHeight = (maxHeight - if (fromLater) 252.dp else 218.dp)
                    .coerceIn(116.dp, minOf(360.dp, (maxWidth - 64.dp).coerceAtLeast(116.dp)))
                LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                    session.note?.takeUnless { it == "Already up to date." }?.let { note -> item { Text(note, style = MaterialTheme.typography.bodySmall) } }
                    if (song != null) {
                        item {
                            AnimatedContent(song, transitionSpec = {
                                    if (state.motion) (fadeIn(tween(200)) + slideInHorizontally(tween(230)) { it / 6 }) togetherWith fadeOut(tween(100))
                                    else fadeIn(tween(80)) togetherWith fadeOut(tween(80))
                                }, label = "Next song") { track ->
                                SwipeSpotifyCard(track, enabled && track.uri == song.uri, state.motion, if (compact) 84.dp else artHeight,
                                    canAdd = selected.isNotEmpty(), onAdd = add, onDefer = save,
                                    onPlay = { vm.play(track) }, onPause = vm::pause)
                            }
                        }
                        if (draft != null) item { Text("Saved from ${draft.sourceName}", style = MaterialTheme.typography.bodyMedium) }
                    } else item {
                        Text(if (fromLater) "Reviewed" else "Collection reviewed", style = MaterialTheme.typography.headlineMedium)
                        if (session.later.isNotEmpty()) {
                            Button(onClick = openLater, modifier = Modifier.padding(top = 16.dp)) { Text("Listen later · ${session.later.size}") }
                        } else if (session.sourceId == SPOTIFY_MATCHED && state.accepted.any { it.uri !in state.exported }) {
                            Button(onClick = openMatches, enabled = enabled, modifier = Modifier.padding(top = 16.dp)) { Text("Match more songs") }
                        } else {
                            Button(onClick = start, enabled = enabled, modifier = Modifier.padding(top = 16.dp)) { Text("Sort another collection") }
                        }
                        TextButton(onClick = home) { Text("Back to Spotify") }
                    }
                }
            }
        }
        val actions: @Composable (Modifier) -> Unit = { modifier ->
            Surface(modifier, shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (song != null) {
                        if (!sideBySide) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (selected.isEmpty()) "Quick picks" else "${selected.size} selected",
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showAll = true }, enabled = enabled) { Text("All playlists") }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (sideBySide) item {
                                TextButton(onClick = { showAll = true }, enabled = enabled) { Text("All playlists") }
                            }
                            items(chips, key = { it.id }) { p ->
                                FilterChip(selected = p.id in selected, enabled = enabled, shape = RoundedCornerShape(20.dp),
                                    onClick = { chosen = chosen.toggle(p.id) },
                                    label = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 190.dp)) },
                                    leadingIcon = if (p.id in selected) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null)
                            }
                        }
                        if (!sideBySide) Text(
                            when {
                                fromLater -> "Swipe left to keep here · Right to add"
                                selected.isEmpty() -> "Swipe left for later · Right to choose playlists"
                                else -> "Swipe left for later · Right to add"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth().padding(top = if (sideBySide) 0.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = save, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text(if (fromLater) "Keep here" else "Later", maxLines = 1)
                            }
                            Button(onClick = add, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text(if (selected.isEmpty()) "Choose" else if (selected.size > 1) "Add to ${selected.size}" else "Add", maxLines = 1)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        UndoButton(vm, enabled && canUndo)
                        if (song != null) TextButton(onClick = {
                                vm.decide(emptySet(), false, laterUri, skip = true, onDone = { if (fromLater) openLater() })
                            }, enabled = enabled) { Text(if (fromLater) "Dismiss" else "Skip") }
                    }
                }
            }
        }
        if (sideBySide) {
            Row(Modifier.fillMaxSize()) {
                card(Modifier.weight(1f).fillMaxHeight())
                actions(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                card(Modifier.weight(1f).fillMaxWidth())
                actions(Modifier.fillMaxWidth().heightIn(max = maxActionsHeight))
            }
        }
    }
    if (showAll) {
        var query by rememberSaveable { mutableStateOf("") }
        var create by rememberSaveable { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { showAll = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).imePadding()) {
                Text("Playlists for this song", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
                SearchField(query, { query = it }, "Find a playlist")
                LazyColumn(Modifier.weight(1f), contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { TextButton(onClick = { create = true }) { Text("New playlist") } }
                    val matches = options.filter { it.name.contains(query.trim(), true) }
                    if (matches.isEmpty()) item { Text("No matching playlists") }
                    items(matches, key = { it.id }) { p ->
                        PlaylistChoice(p.name, "", p.id in selected, enabled) { chosen = chosen.toggle(p.id) }
                    }
                }
                Button(onClick = { showAll = false }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Done · ${selected.size} selected") }
            }
        }
        if (create) CreatePlaylist(vm, state, { create = false }) { id ->
            chosen = chosen + id
            query = ""
            create = false
        }
    }
}

private fun List<String>.toggle(id: String) = if (id in this) this - id else this + id

@Composable
private fun UndoButton(vm: SpotifyViewModel, enabled: Boolean) {
    TextButton(onClick = vm::undo, enabled = enabled) {
        Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Undo last swipe", maxLines = 1)
    }
}

@Composable
private fun PendingChanges(pending: SpotifyPending, state: SpotifyUiState, vm: SpotifyViewModel) {
    val enabled = !state.busy
    val ops = pending.decision.mutations
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(if (pending.undo) "Undo paused" else "Changes paused", style = MaterialTheme.typography.headlineSmall)
            Text("Retry checks Spotify before continuing.")
        }
        items(ops) { op ->
            val name = state.playlists.find { it.id == op.playlistId }?.name ?: "Playlist unavailable"
            Text("$name · " + if (op.complete) "Complete" else "Pending")
        }
        item {
            Button(onClick = vm::retry, enabled = enabled) { Text("Retry pending change") }
            if (pending.undo) {
                TextButton(onClick = vm::keepCurrentState, enabled = enabled) { Text("Keep current Spotify state") }
            } else {
                if (ops.lastOrNull()?.add == false && !ops.last().complete && ops.dropLast(1).all { it.complete }) {
                    TextButton(onClick = vm::keepSource, enabled = enabled) { Text("Keep song in source") }
                }
                if (ops.none { !it.add && it.started }) {
                    Text("Stopping keeps any changes already made in Spotify and leaves this song for review.")
                    TextButton(onClick = vm::stopAdding, enabled = enabled) { Text("Stop adding") }
                }
            }
        }
    }
}


@Composable
private fun ExportSongs(state: SpotifyUiState, vm: SpotifyViewModel, sortMatches: () -> Unit) {
    val context = LocalContext.current
    val matching = state.matchSong
    val enabled = !state.busy
    var query by rememberSaveable { mutableStateOf("") }
    var custom by rememberSaveable(matching?.uri) { mutableStateOf(state.matchQuery) }
    var editingSearch by rememberSaveable(matching?.uri) { mutableStateOf(false) }
    var pendingOnly by rememberSaveable { mutableStateOf(true) }
    val pending = remember(state.accepted, state.exported) { state.accepted.count { it.uri !in state.exported } }
    val filtered = remember(state.accepted, state.exported, query, pendingOnly, pending) {
        state.accepted.filter { song ->
            (!pendingOnly || pending == 0 || song.uri !in state.exported) && song.matches(query.trim())
        }.sortedBy { it.uri in state.exported }
    }
    val confirmed = remember(state.confirmed, state.accepted) { state.confirmed.tracksFor(state.accepted) }
    var continuous by rememberSaveable { mutableStateOf(false) }
    val next = remember(continuous, matching, filtered, state.exported) {
        if (!continuous || matching == null) null else filtered.asSequence()
            .dropWhile { it.uri != matching.uri }.drop(1).firstOrNull { it.uri !in state.exported }
    }
    val localScroll = rememberLazyListState()
    val resultsScroll = rememberLazyListState()
    LaunchedEffect(matching?.uri) { resultsScroll.scrollToItem(0) }
    LaunchedEffect(query, pendingOnly) { localScroll.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        if (matching == null && state.accepted.isNotEmpty()) {
            SearchField(query, { query = it }, "Find a local song")
            if (state.exported.isNotEmpty() && pending > 0) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(pendingOnly, { pendingOnly = true }, label = { Text("To match · $pending") })
                    FilterChip(!pendingOnly, { pendingOnly = false }, label = { Text("All · ${state.accepted.size}") })
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = if (matching == null) localScroll else resultsScroll,
            contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (matching != null) {
                item {
                    val repository = remember { MusicRepository(context.applicationContext) }
                    val localArt by produceState<android.graphics.Bitmap?>(null, matching) {
                        value = null
                        value = withContext(Dispatchers.IO) {
                            runCatching { repository.artwork(matching, thumbnail = true) }.getOrNull()
                        }
                    }
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                localArt?.let { Image(it.asImageBitmap(), "Local artwork", Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop) }
                                Column(Modifier.weight(1f)) {
                                    Text("On this device", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(matching.title.trim(), style = MaterialTheme.typography.titleMedium)
                                    Text(matching.artist, style = MaterialTheme.typography.bodyMedium)
                                    Text(edition(matching.album, matching.durationMs), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            state.matchedIsrc?.let {
                                Text("ISRC match · $it", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.matches.isNotEmpty()) item { TextButton(enabled = enabled, onClick = { editingSearch = !editingSearch }) {
                            Text(if (editingSearch) "Close search" else "Edit search")
                        } }
                        item { TextButton(enabled = enabled, onClick = {
                            context.startActivity(Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                .putExtra(MainActivity.EDIT_ACCEPTED, matching.uri))
                        }) { Text("Song details") } }
                        if (continuous) item { TextButton(onClick = {
                            if (next == null) vm.clearMatches() else vm.search(next)
                        }, enabled = enabled) { Text(if (next == null) "Finish" else "Skip for now") } }
                    }
                    if (editingSearch || (enabled && state.matches.isEmpty())) {
                        OutlinedTextField(custom, { custom = it }, label = { Text("Spotify search") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true)
                        TextButton(onClick = { editingSearch = false; vm.search(matching, custom.trim()) },
                            enabled = enabled && custom.isNotBlank()) { Text("Search again") }
                    }
                    if (enabled && state.matches.isEmpty() && state.error == null) {
                        Text("No matches. Try a shorter title, or identify the audio in Song details.")
                    } else if (state.matches.isNotEmpty()) {
                        Text("Choose a Spotify version", style = MaterialTheme.typography.titleMedium)
                        if (continuous) Text("Skipped songs stay on your list.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(state.matches, key = { it.uri }) { match ->
                    val sameAlbum = state.matchedIsrc != null && matching.album.isNotBlank() &&
                        matching.album != "Unknown album" && musicKey(matching.album) == musicKey(match.album)
                    Surface(shape = RoundedCornerShape(22.dp), color = if (sameAlbum)
                        MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (sameAlbum) Text("Matching ISRC and album title", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SpotifyCover(match, Modifier.size(60.dp))
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(match.title, style = MaterialTheme.typography.titleMedium)
                                    Text(match.artist, style = MaterialTheme.typography.bodyMedium)
                                    Text(match.edition(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val liked = match.uri in state.liked
                            if (liked) Text("Already liked", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.play(match) }, enabled = enabled) { Text("Listen") }
                                Button(onClick = { vm.saveMatch(match, next) }, enabled = enabled) {
                                    Text(if (liked) "Confirm match" else "Save to Liked Songs")
                                }
                            }
                        }
                    }
                }
            } else {
                if (state.accepted.isNotEmpty() && query.isBlank()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val first = filtered.firstOrNull { it.uri !in state.exported }
                        Text(if (pending == 0) "All accepted songs matched."
                            else "Check recording IDs first, then search by title and artist. Confirm each version before saving to Liked Songs.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        if (first != null) Button(onClick = { continuous = true; vm.search(first) }, enabled = enabled,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (pending == state.accepted.size) "Start matching" else "Continue matching · $pending left")
                        }
                        if (state.accepted.any { it.uri in state.exported && state.confirmed.recordings[it.uri] == null }) {
                            Text("For songs saved in an older version, confirm the recording once to include it in sorting.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (confirmed.isNotEmpty()) OutlinedButton(
                            onClick = sortMatches, enabled = enabled && state.session?.pending == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Sort matched songs · ${confirmed.size}") }
                        if (state.session?.pending != null && confirmed.isNotEmpty()) {
                            Text("Review the pending change in Spotify before sorting.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (state.accepted.isEmpty() && !state.busy) item { Text("No accepted local songs yet. Keep songs in local Review, then return here.") }
                if (filtered.isEmpty() && state.accepted.isNotEmpty()) item { Text("No matching songs") }
                items(filtered, key = { it.uri }) { song ->
                    val linked = state.confirmed.recordings[song.uri]
                    val description = when {
                        linked != null -> "Matched · ${linked.title} · ${linked.artist}"
                        song.uri in state.exported -> "Already saved · Confirm version to sort"
                        else -> song.artist
                    }
                    MusicRow(song.title, description, enabled) { continuous = false; vm.search(song) }
                }
            }
        }
    }
}

@Composable
private fun PlaylistChoice(title: String, detail: String, selected: Boolean, enabled: Boolean, single: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (single) RadioButton(selected, onClick = null, enabled = enabled)
            else Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
private fun SwipeSpotifyCard(track: SpotifyTrack, enabled: Boolean, motion: Boolean, artHeight: Dp, canAdd: Boolean, onAdd: () -> Unit, onDefer: () -> Unit, onPlay: () -> Unit, onPause: () -> Unit) {
    val context = LocalContext.current
    val addCurrent by rememberUpdatedState(onAdd)
    val deferCurrent by rememberUpdatedState(onDefer)
    var drag by remember(track.uri) { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 88.dp.toPx() }
    val offset by animateFloatAsState(drag, if (drag == 0f) tween(if (motion) 180 else 0) else tween(0), label = "Card return")
    val haptics = LocalHapticFeedback.current
    val crossed = kotlin.math.abs(drag) > threshold
    LaunchedEffect(crossed) { if (crossed) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().graphicsLayer {
            if (motion) {
                translationX = offset * .76f
                rotationZ = (offset / threshold).coerceIn(-2f, 2f) * 3f
            }
        }
            .pointerInput(track.uri, enabled, canAdd) {
            if (enabled) detectHorizontalDragGestures(
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        drag = (drag + delta).coerceIn(-threshold * 2, threshold * 2)
                    },
                onDragCancel = { drag = 0f },
                onDragEnd = {
                    when { drag > threshold -> addCurrent(); drag < -threshold -> deferCurrent() }
                    drag = 0f
                },
            )
    }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (artHeight < 100.dp) Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SpotifyCover(track, Modifier.size(artHeight))
                if (crossed) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(24.dp)) {
                    Text(if (drag < 0) "Listen later" else if (canAdd) "Release to add" else "Choose playlists",
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.fillMaxWidth()) {
                if (artHeight >= 100.dp) Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = edition(track.album.takeUnless { it.equals(track.title, true) }.orEmpty(), track.durationMs)
                if (details.isNotBlank()) Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton(onClick = onPlay, enabled = enabled, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.PlayArrow, "Play")
                }
                IconButton(onClick = onPause, enabled = enabled) { Icon(Icons.Default.Pause, "Pause") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open.spotify.com/track/${track.uri.substringAfterLast(':')}")))
                }) {
                    Text("Open in Spotify", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Default.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                }
            }
        }
    }
}

private fun edition(album: String, duration: Long): String =
    listOfNotNull(album.takeIf { it.isNotBlank() }, duration.takeIf { it > 0 }?.let {
        "%d:%02d".format(it / 60_000, it / 1000 % 60)
}).joinToString(" · ")

private fun SpotifyTrack.edition() = edition(album, durationMs)

internal fun SpotifyDecision.summary(): String {
    val additions = mutations.count { it.add && it.changed }
    val moved = mutations.any { !it.add && it.changed }
    return when {
        skipped -> if (fromLater) "Removed from Listen later" else "Skipped"
        deferred -> "Saved for later"
        moved -> "Moved to ${destinations.size} " + if (destinations.size == 1) "playlist" else "playlists"
        additions == 0 -> "Already in the selected playlists"
        additions == 1 -> "Added to 1 playlist"
        else -> "Added to $additions playlists"
    }
}

private val LocalSpotifyArtwork = staticCompositionLocalOf<SpotifyArtwork> { error("No Spotify screen") }

// Memory only, scoped to this account and screen. Requests for the same URL share a lock.
private class SpotifyArtwork {
    private val cache = object : android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val locks = List(3) { Mutex() }
    fun cached(url: String) = cache.get(url)

    suspend fun load(source: String): Bitmap? = withContext(Dispatchers.IO) {
        locks[Math.floorMod(source.hashCode(), locks.size)].withLock {
            cached(source)?.let { return@withLock it }
            val url = URL(source)
            require(url.protocol == "https" && (url.host == "i.scdn.co" || url.host.endsWith(".scdn.co")))
            val connection = url.openConnection() as java.net.HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.instanceFollowRedirects = false
                val limit = 4 * 1024 * 1024
                if (connection.responseCode != 200 || connection.contentLengthLong > limit) return@withLock null
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > limit) return@withLock null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 768) inSampleSize *= 2
                }
                currentCoroutineContext().ensureActive()
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { cache.put(source, it) }
            } finally { connection.disconnect() }
        }
    }
}

@Composable
private fun SpotifyCover(track: SpotifyTrack, modifier: Modifier) {
    val covers = LocalSpotifyArtwork.current
    val source = track.artwork
    var artwork by remember(covers, source) { mutableStateOf(covers.cached(source)) }
    LaunchedEffect(covers, source) {
        if (source.isBlank() || artwork != null) return@LaunchedEffect
        artwork = try { covers.load(source) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
        artwork?.let { Image(it.asImageBitmap(), "Album artwork for ${track.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Icon(Icons.Default.MusicNote, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
