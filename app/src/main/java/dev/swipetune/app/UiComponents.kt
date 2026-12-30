package dev.swipetune.app

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val ScreenEdge = 16.dp
internal val ListItemInset = 8.dp

@Composable
internal fun FrostedSurface(
    modifier: Modifier = Modifier,
    state: AppUiState? = null,
    shape: RoundedCornerShape = RoundedCornerShape(28.dp),
    content: @Composable () -> Unit,
) {
    val tint = playerLight().accent
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = shape,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(
            tint.copy(alpha = .38f), colors.outlineVariant.copy(alpha = .19f),
        ))),
    ) {
        Box {
            if (state?.artworkAtmosphere == true) state.metadata?.artwork?.let { art ->
                Image(
                    bitmap = art.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().graphicsLayer {
                        scaleX = 1.22f
                        scaleY = 1.55f
                        alpha = .15f
                    }.blur(26.dp),
                )
            }
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(
                tint.copy(alpha = .11f), colors.surfaceContainerHigh.copy(alpha = .42f),
            ))))
            content()
        }
    }
}

@Composable
internal fun windowSize(): androidx.compose.ui.unit.DpSize {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { androidx.compose.ui.unit.DpSize(size.width.toDp(), size.height.toDp()) }
}

@Composable
internal fun SearchField(
    value: String, hint: String, modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null, onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    TextField(
        value = value, onValueChange = onChange, singleLine = true,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth(),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .78f),
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (value.isEmpty() && action == null) null else ({
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onChange(""); focus.clearFocus() }) { Icon(Icons.Default.Close, "Clear search") }
                }
                action?.invoke()
            }
        }),
    )
}

@Composable
internal fun ExpressiveVerticalScrollbar(
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
) {
    val metrics by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            val visible = layout.visibleItemsInfo.size
            ScrollbarMetrics(
                totalItems = total,
                visibleItems = visible,
                firstVisibleItem = listState.firstVisibleItemIndex,
                canScroll = listState.canScrollBackward || listState.canScrollForward,
            )
        }
    }
    if (!metrics.canScroll || metrics.totalItems <= 0) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val indicatorWidth by animateDpAsState(
        targetValue = if (dragging) 10.dp else 5.dp,
        animationSpec = tween(140),
        label = "library scrollbar width",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .72f)
    val indicatorColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier
            .fillMaxHeight()
            .width(28.dp)
            .pointerInput(metrics.totalItems) {
            fun scrollToPosition(y: Float) {
                val progress = (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                val target = (progress * (metrics.totalItems - 1)).roundToInt()
                scope.launch { listState.scrollToItem(target) }
            }
            detectDragGestures(
                onDragStart = { start ->
                    dragging = true
                    dragY = start.y
                    scrollToPosition(dragY)
                },
                onDragCancel = { dragging = false },
                onDragEnd = { dragging = false },
                onDrag = { change, amount ->
                    change.consume()
                    dragY = (dragY + amount.y).coerceIn(0f, size.height.toFloat())
                    scrollToPosition(dragY)
                },
            )
        },
    ) {
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val minThumbPx = with(density) { 48.dp.toPx() }
        val thumbHeight = (heightPx * metrics.visibleItems / metrics.totalItems.toFloat())
            .coerceIn(minThumbPx.coerceAtMost(heightPx), heightPx)
        val maxFirst = (metrics.totalItems - metrics.visibleItems).coerceAtLeast(1)
        val progress = (metrics.firstVisibleItem / maxFirst.toFloat()).coerceIn(0f, 1f)
        val thumbTop = progress * (heightPx - thumbHeight)
        val indicatorWidthPx = with(density) { indicatorWidth.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width - with(density) { 7.dp.toPx() }
            drawLine(trackColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = with(density) { 2.dp.toPx() }, cap = StrokeCap.Round)
            drawLine(
                indicatorColor,
                Offset(x, thumbTop),
                Offset(x, thumbTop + thumbHeight),
                strokeWidth = indicatorWidthPx,
                cap = StrokeCap.Round,
            )
        }
    }
}

private data class ScrollbarMetrics(
    val totalItems: Int,
    val visibleItems: Int,
    val firstVisibleItem: Int,
    val canScroll: Boolean,
)

@Composable
internal fun LibraryArtwork(
    song: SongRef,
    viewModel: MusicViewModel,
    modifier: Modifier,
    shape: RoundedCornerShape,
    fallback: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.MusicNote,
    large: Boolean = false,
) {
    var artwork by remember(song.uri, song.edit) { mutableStateOf(viewModel.cachedArtwork(song)) }
    LaunchedEffect(song.uri, song.edit, large) {
        if (artwork == null || large) artwork = viewModel.loadArtwork(song, large)
    }
    Surface(modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (artwork != null) {
            artwork?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        } else {
            Box(contentAlignment = Alignment.Center) { Icon(fallback, null, tint = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
internal fun TrackActions(
    song: SongRef, index: Int, lastIndex: Int, onMove: (Int) -> Unit,
    onRemove: () -> Unit, destination: String, onCopy: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, "Options for ${song.title}") }
        DropdownMenu(expanded, { expanded = false }) {
            if (onCopy != null) DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { expanded = false; onCopy() })
            DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { expanded = false; onMove(index - 1) })
            DropdownMenuItem(text = { Text("Move down") }, enabled = index < lastIndex, onClick = { expanded = false; onMove(index + 1) })
            DropdownMenuItem(text = { Text("Remove from $destination") }, enabled = lastIndex > 0 || destination != "queue",
                onClick = { expanded = false; onRemove() })
        }
    }
}

internal fun formatExpressiveTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
