package dev.swipetune.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun CompactGlassPlayer(state: AppUiState, viewModel: MusicViewModel, onOpenPlayer: () -> Unit) {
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
