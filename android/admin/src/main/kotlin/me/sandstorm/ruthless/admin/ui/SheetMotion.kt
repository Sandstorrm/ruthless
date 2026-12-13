package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What a row of tabs shows: the new view slides in from the side its tab is on, and the height eases to fit it. */
@Composable
fun ViewSlide(view: Int, modifier: Modifier = Modifier, horizontalAlignment: Alignment.Horizontal = Alignment.Start, content: @Composable ColumnScope.(Int) -> Unit) {
    AnimatedContent(
        targetState = view,
        modifier = modifier,
        transitionSpec = {
            val side = if (targetState > initialState) 1 else -1
            (slideInHorizontally(tween(SLIDE_MS)) { side * it / 6 } + fadeIn(tween(SLIDE_MS))) togetherWith fadeOut(tween(90)) using
                SizeTransform(clip = true) { _, _ -> tween(SLIDE_MS) }
        },
        label = "view",
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = horizontalAlignment) { content(shown) }
    }
}

private const val SLIDE_MS = 350

/** Fades an edge of a scrolling box while there is more that way, so what runs on is not sliced off. Goes before the scroll. */
fun Modifier.fadingEdges(state: ScrollableState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val edge = min(32.dp.toPx(), size.height / 2)
        if (state.canScrollBackward) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, edge), size = Size(size.width, edge), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - edge, size.height),
                topLeft = Offset(0f, size.height - edge), size = Size(size.width, edge), blendMode = BlendMode.DstIn,
            )
        }
    }

/** The same for a box that scrolls sideways, laid out from the right (`reverseLayout`): older is to the left. */
fun Modifier.fadingEdgesAcross(state: ScrollableState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val edge = min(24.dp.toPx(), size.width / 4)
        if (state.canScrollForward) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, edge), size = Size(edge, size.height), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollBackward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - edge, size.width),
                topLeft = Offset(size.width - edge, 0f), size = Size(edge, size.height), blendMode = BlendMode.DstIn,
            )
        }
    }

/** A finger swipes this away, sideways or down; short of far enough, it springs back. [onAway] runs once it has left. */
fun Modifier.swipeAway(onAway: () -> Unit): Modifier = composed {
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val away by rememberUpdatedState(onAway)
    offset { IntOffset(offset.value.x.roundToInt(), offset.value.y.roundToInt()) }
        .graphicsLayer { alpha = 1f - min(0.7f, max(abs(offset.value.x) / max(size.width, 1f), offset.value.y / max(size.height * 3, 1f))) }
        .pointerInput(Unit) {
            var across: Boolean? = null
            var at = Offset.Zero
            fun back() { scope.launch { offset.animateTo(Offset.Zero) } }
            detectDragGestures(
                onDragStart = { across = null; at = Offset.Zero },
                onDrag = { change, amount ->
                    change.consume()
                    val sideways = across ?: (abs(amount.x) > abs(amount.y)).also { across = it }
                    at = if (sideways) Offset(at.x + amount.x, 0f) else Offset(0f, at.y + amount.y)
                    val now = Offset(at.x, max(0f, at.y))
                    scope.launch { offset.snapTo(now) }
                },
                onDragEnd = {
                    val far = abs(at.x) > 80.dp.toPx() || at.y > 32.dp.toPx()
                    if (!far) back() else scope.launch {
                        offset.animateTo(if (across == true) Offset(if (at.x > 0) size.width * 1.5f else -size.width * 1.5f, 0f) else Offset(0f, size.height * 3f), tween(200))
                        away()
                    }
                },
                onDragCancel = { back() },
            )
        }
}
