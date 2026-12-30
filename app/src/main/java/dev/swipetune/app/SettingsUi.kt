package dev.swipetune.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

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
internal fun ExpressiveSettings(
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
