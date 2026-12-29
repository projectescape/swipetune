package dev.swipetune.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class ExpressiveScreen { LIBRARY, REVIEW_SETUP, REVIEW, REVIEW_DECISIONS, SETTINGS }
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
