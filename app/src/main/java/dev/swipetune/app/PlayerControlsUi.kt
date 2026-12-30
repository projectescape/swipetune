package dev.swipetune.app

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs

@Composable
internal fun ExpressiveArtwork(state: AppUiState, modifier: Modifier, shape: RoundedCornerShape) {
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
internal fun PlayingBars(isPlaying: Boolean, motionEnabled: Boolean, color: Color = playerLight().accent) {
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
internal fun MorphingPlayButton(isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveSeekBar(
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
