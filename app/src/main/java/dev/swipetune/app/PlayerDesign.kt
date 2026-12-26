package dev.swipetune.app

import android.graphics.Bitmap
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class CoverLight(val accent: Color, val wash: Color, val edge: Color, val ink: Color)

private val LocalLight = compositionLocalOf<CoverLight?> { null }
private val LocalCoverScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
private val LocalExpanded = compositionLocalOf { false }
internal val LocalMotion = compositionLocalOf { true }

@Composable
internal fun playerLight(): CoverLight {
    val colors = MaterialTheme.colorScheme
    return LocalLight.current ?: CoverLight(colors.primary, colors.primary, colors.tertiary, colors.onPrimary)
}

// Sample a small fixed grid. A muted or monochrome cover keeps the phone's accent.
private fun sampleCover(bitmap: Bitmap, dark: Boolean): CoverLight? {
    val hsl = FloatArray(3)
    val weights = FloatArray(24)
    val samples = IntArray(24)
    val best = FloatArray(24)
    for (y in 0 until 12) for (x in 0 until 12) {
        val pixel = bitmap[(2 * x + 1) * bitmap.width / 24, (2 * y + 1) * bitmap.height / 24]
        if (android.graphics.Color.alpha(pixel) < 160) continue
        ColorUtils.colorToHSL(pixel, hsl)
        if (hsl[1] < .18f || hsl[2] !in 0.1f..0.9f) continue
        val score = hsl[1] * (1f - kotlin.math.abs(hsl[2] - .5f))
        val bucket = (hsl[0] / 15).toInt().coerceIn(0, 23)
        weights[bucket] += score
        if (score > best[bucket]) {
            samples[bucket] = pixel
            best[bucket] = score
        }
    }
    val main = weights.indices.maxBy { weights[it] }
    if (weights[main] < 2f) return null
    val second = weights.indices.filter { kotlin.math.abs(it - main) in 3..21 }.maxBy { weights[it] }
    ColorUtils.colorToHSL(samples[main], hsl)
    val hue = hsl[0]
    val saturation = hsl[1].coerceIn(.48f, .83f)
    var lightness = if (dark) .80f else .34f
    var accent = Color.hsl(hue, saturation, lightness)
    // Keep a margin for the selected row's translucent tint, including bright green covers.
    while (!dark && ColorUtils.calculateContrast(accent.toArgb(), android.graphics.Color.WHITE) < 6.2 && lightness > .16f) {
        lightness -= .02f
        accent = Color.hsl(hue, saturation, lightness)
    }
    val edgeHue = if (weights[second] > weights[main] * .16f) {
        ColorUtils.colorToHSL(samples[second], hsl)
        hsl[0]
    } else (hue + 26f) % 360f
    return CoverLight(
        accent,
        Color.hsl(hue, .70f, if (dark) .52f else .60f),
        Color.hsl(edgeHue, .60f, .55f),
        if (dark) Color.hsl(hue, .45f, .12f) else Color.White,
    )
}

@Composable
internal fun PlayerScene(state: AppUiState, expanded: Boolean, content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val art = state.metadata?.artwork
    val fallback = playerLight()
    var sampled by remember(dark, state.artworkAtmosphere) { mutableStateOf<CoverLight?>(null) }
    LaunchedEffect(art, dark, state.artworkAtmosphere, state.nowPlayingUri) {
        if (!state.artworkAtmosphere || state.nowPlayingUri == null) {
            sampled = null
        } else if (art == null) {
            // Avoid a flash of system color while the next cover is decoded.
            kotlinx.coroutines.delay(250)
            sampled = null
        } else {
            sampled = withContext(Dispatchers.Default) { runCatching { sampleCover(art, dark) }.getOrNull() }
        }
    }
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            LocalLight provides (sampled ?: fallback),
            LocalMotion provides state.expressiveMotion,
            LocalExpanded provides expanded,
            LocalCoverScope provides this,
            content = content,
        )
    }
}

@Composable
internal fun Modifier.playerCover(fullSize: Boolean): Modifier {
    val shared = LocalCoverScope.current ?: return this
    if (!LocalMotion.current) return this
    val show = LocalExpanded.current == fullSize
    val original = this
    return with(shared) {
        original.sharedElementWithCallerManagedVisibility(
            rememberSharedContentState("now-playing-cover"),
            show,
            boundsTransform = { _, _ -> tween(durationMillis = 335) },
        )
    }
}

@Composable
internal fun AmbientBackground(immersive: Boolean, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val light = playerLight()
    val duration = if (LocalMotion.current) 480 else 90
    val wash by animateColorAsState(light.wash, tween(duration), label = "cover wash")
    val edge by animateColorAsState(light.edge, tween(duration), label = "cover reflection")
    val intensity = if (!enabled) 0f else if (immersive) .32f else .105f
    Spacer(Modifier.fillMaxSize().background(colors.background).drawBehind {
        if (intensity == 0f) return@drawBehind
        val width = size.width
        val height = size.height
        drawRect(Brush.radialGradient(listOf(wash.copy(alpha = intensity), wash.copy(alpha = 0f)),
            center = Offset(width * .18f, height * if (immersive) .21f else .01f),
            radius = height * if (immersive) .63f else .38f))
        drawRect(Brush.radialGradient(listOf(edge.copy(alpha = intensity * .78f), edge.copy(alpha = 0f)),
            center = Offset(width, height * if (immersive) .46f else .12f), radius = height * .52f))
    })
}

@Composable
internal fun Modifier.pressResponse(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalMotion.current
    val scale by animateFloatAsState(if (pressed && motion) .94f else 1f,
        tween(if (pressed) 80 else 150), label = "touch")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
internal fun PlayerOption(active: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val light = playerLight()
    val surface by animateColorAsState(if (active) light.accent.copy(alpha = .19f) else Color.Transparent, tween(160), label = "option")
    val interaction = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { selected = active }.pressResponse(interaction),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = surface,
            contentColor = if (active) light.accent else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        interactionSource = interaction,
        content = icon,
    )
}

@Composable
internal fun Modifier.verticalPlayerGesture(up: Boolean, enabled: Boolean, onCommit: () -> Unit): Modifier {
    val action by rememberUpdatedState(onCommit)
    if (!enabled) return this
    var drag by remember { mutableFloatStateOf(0f) }
    val motion = LocalMotion.current
    val offset by animateFloatAsState(drag, tween(if (drag == 0f) 175 else 0), label = "player gesture")
    return graphicsLayer { if (motion) translationY = offset * .55f }
        .pointerInput(up) {
            val limit = (if (up) 36.dp else 72.dp).toPx()
            detectVerticalDragGestures(
                onDragCancel = { drag = 0f },
                onDragEnd = {
                    if (kotlin.math.abs(drag) >= limit) action()
                    drag = 0f
                },
                onVerticalDrag = { change, amount ->
                    change.consume()
                    val travel = limit * 2f
                    drag = if (up) (drag + amount).coerceIn(-travel, 0f) else (drag + amount).coerceIn(0f, travel)
                },
            )
        }
}
