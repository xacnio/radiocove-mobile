package dev.xacnio.radiocove.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun Scrollbar(state: LazyListState, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues()) {
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val shown = info.visibleItemsInfo.size
    Scrollbar(
        long = shown > 0 && total > shown * 2,
        scrolling = state.isScrollInProgress,
        progress = {
            val first = state.layoutInfo.visibleItemsInfo.firstOrNull()
            val partial = if (first != null && first.size > 0) state.firstVisibleItemScrollOffset / first.size.toFloat() else 0f
            ((state.firstVisibleItemIndex + partial) / (total - shown).coerceAtLeast(1)).coerceIn(0f, 1f)
        },
        jump = { state.scrollToItem((it * (total - shown).coerceAtLeast(0)).roundToInt()) },
        modifier = modifier,
        padding = padding,
    )
}

@Composable
fun Scrollbar(state: LazyGridState, columns: Int, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues()) {
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val shown = info.visibleItemsInfo.size
    Scrollbar(
        long = shown > 0 && total > shown * 2,
        scrolling = state.isScrollInProgress,
        progress = { (state.firstVisibleItemIndex.toFloat() / (total - shown).coerceAtLeast(1)).coerceIn(0f, 1f) },
        jump = { state.scrollToItem(((it * (total - shown).coerceAtLeast(0)).roundToInt() / columns) * columns) },
        modifier = modifier,
        padding = padding,
    )
}

@Composable
private fun Scrollbar(
    long: Boolean,
    scrolling: Boolean,
    progress: () -> Float,
    jump: suspend (Float) -> Unit,
    modifier: Modifier,
    padding: PaddingValues,
) {
    if (!long) return
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(0f) }
    var active by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) active = true else {
            delay(1500)
            active = false
        }
    }
    val alpha by animateFloatAsState(if (active) 1f else 0f, if (active) snap() else tween(400), label = "scrollbar")
    val width by animateDpAsState(if (dragging) 8.dp else 5.dp, label = "thumb")
    val color by animateColorAsState(if (dragging) p.accent else p.muted.copy(alpha = 0.7f), tween(120), label = "thumbColor")
    BoxWithConstraints(modifier.fillMaxHeight().width(32.dp).padding(padding)) {
        val thumb = 52.dp
        val track = constraints.maxHeight - with(androidx.compose.ui.platform.LocalDensity.current) { thumb.toPx() }
        val at = if (dragging) fraction else progress()
        Box(
            Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(0, (at * track).roundToInt()) }
                .size(32.dp, thumb)
                .graphicsLayer { this.alpha = alpha }
                .then(
                    if (active) Modifier.pointerInput(track) {
                        detectVerticalDragGestures(
                            onDragStart = { fraction = progress(); dragging = true },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, dy ->
                            change.consume()
                            fraction = (fraction + dy / track).coerceIn(0f, 1f)
                            val target = fraction
                            scope.launch { jump(target) }
                        }
                    } else Modifier,
                ),
        ) {
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 3.dp).size(width, thumb)
                    .clip(RoundedCornerShape(50)).background(color),
            )
        }
    }
}
