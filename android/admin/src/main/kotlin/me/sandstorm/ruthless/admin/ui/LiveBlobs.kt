package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// The blobs of the empty live box: the panel's header shapes (server/src/lib/hero-shapes.ts), ported. A shape is an outline
// seen from a point (distance at every angle) with optional cut-outs; every frame of the animation blends it with a wobbling
// blob, so it reads as a blob that is trying to be the shape. The same four, with the same numbers, as the panel's.

private data class Pt(val x: Float, val y: Float)
private class Outline(val center: Pt, val radius: (Float) -> Float)
private class Shape(val body: Outline, val holes: List<Outline> = emptyList(), val parts: List<Outline> = emptyList())

/** One blob: per frame, the points of each of its rings on a 100 by 100 grid. */
private class Frames(val frames: List<List<FloatArray>>, val nonZero: Boolean)

private const val TURN = (2 * PI).toFloat()

private fun rayRadius(poly: List<Pt>, c: Pt, angle: Float): Float {
    val dx = cos(angle)
    val dy = sin(angle)
    var best = 0f
    for (i in poly.indices) {
        val p = poly[i]
        val q = poly[(i + 1) % poly.size]
        val ex = q.x - p.x
        val ey = q.y - p.y
        val denom = dx * ey - dy * ex
        if (abs(denom) < 1e-6f) continue
        val t = ((p.x - c.x) * ey - (p.y - c.y) * ex) / denom
        val u = ((p.x - c.x) * dy - (p.y - c.y) * dx) / denom
        if (t > 0 && u >= 0 && u <= 1 && t > best) best = t
    }
    return best
}

private fun points(vararg xy: Number): List<Pt> = xy.toList().chunked(2) { Pt(it[0].toFloat(), it[1].toFloat()) }
private fun polar(poly: List<Pt>, c: Pt) = Outline(c) { rayRadius(poly, c, it) }
private fun hole(poly: List<Pt>) = polar(poly, Pt(poly.map { it.x }.average().toFloat(), poly.map { it.y }.average().toFloat()))
private fun dot(x: Float, y: Float, r: Float) = Outline(Pt(x, y)) { r }
private fun oval(center: Pt, rx: Float, ry: Float, tilt: Float) = Outline(center) { a -> 1f / hypot(cos(a - tilt) / rx, sin(a - tilt) / ry) }

/** A rectangle with round corners, as points going round from its top edge. */
private fun rounded(x1: Float, y1: Float, x2: Float, y2: Float, r: Float): List<Pt> {
    fun corner(cx: Float, cy: Float, from: Float) = List(7) { i ->
        val a = from + (i / 6f) * (TURN / 4)
        Pt(cx + r * cos(a), cy + r * sin(a))
    }
    return corner(x2 - r, y1 + r, -TURN / 4) + corner(x2 - r, y2 - r, 0f) + corner(x1 + r, y2 - r, TURN / 4) + corner(x1 + r, y1 + r, TURN / 2)
}

private fun gamepad() = Shape(
    polar(points(22, 24, 40, 22, 60, 22, 78, 24, 88, 32, 93, 48, 96, 66, 93, 76, 86, 80, 78, 78, 70, 70, 62, 62, 38, 62, 30, 70, 22, 78, 14, 80, 7, 76, 4, 66, 7, 48, 12, 32), Pt(50f, 45f)),
    holes = listOf(
        hole(points(25.5, 30, 34.5, 30, 34.5, 38.5, 43, 38.5, 43, 47.5, 34.5, 47.5, 34.5, 56, 25.5, 56, 25.5, 47.5, 17, 47.5, 17, 38.5, 25.5, 38.5)),
        dot(65f, 48f, 6.5f), dot(76f, 36f, 6.5f),
    ),
)

private fun video() = Shape(polar(rounded(4f, 17f, 96f, 83f, 22f), Pt(50f, 50f)), holes = listOf(hole(points(39, 32, 70, 50, 39, 68))))

private fun note() = Shape(
    polar(points(44, 8, 60, 8, 77, 17, 87, 32, 86, 50, 78, 38, 70, 34, 60, 32, 60, 76, 44, 76), Pt(52f, 19f)),
    parts = listOf(oval(Pt(40f, 76f), 21f, 16f, -0.4f)),
)

private fun chat(): Shape {
    val box = rounded(5f, 10f, 95f, 72f, 24f)
    // The tail goes into the bottom edge, after the two right-hand corners of seven points each.
    val bubble = box.subList(0, 14) + points(46, 72, 17, 93, 27, 72) + box.subList(14, box.size)
    return Shape(polar(bubble, Pt(50f, 42f)), holes = listOf(dot(30f, 41f, 7f), dot(50f, 41f, 7f), dot(70f, 41f, 7f)))
}

private fun mulberry32(start: Int): () -> Float {
    var seed = start
    return {
        seed += 0x6d2b79f5
        var t = (seed xor (seed ushr 15)) * (1 or seed)
        t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
        ((t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0).toFloat()
    }
}

/** How much of each frame is the shape; the rest is blob. */
private val SHAPE_SHARE = floatArrayOf(0.62f, 0.88f, 0.7f, 0.95f, 0.76f)

private fun frames(shape: Shape, seed: Int): Frames {
    val rand = mulberry32(seed)
    fun mean(o: Outline) = (0 until 48).map { o.radius(it / 48f * TURN) }.average().toFloat()
    val rings = buildList {
        add(Triple(shape.body, 96, 1f))
        shape.parts.forEach { add(Triple(it, 28, 0.5f)) } // Parts wobble less, so they stay joined.
        shape.holes.forEach { add(Triple(it, 28, 0.8f)) }
    }
    val means = rings.map { mean(it.first) }
    val all = SHAPE_SHARE.map { share ->
        val phases = FloatArray(3) { rand() * TURN }
        fun wobble(a: Float) = 1f + 0.07f * cos(2 * a + phases[0]) + 0.05f * cos(3 * a + phases[1]) + 0.03f * cos(5 * a + phases[2])
        rings.mapIndexed { r, (outline, count, wobbliness) ->
            val ring = FloatArray(count * 2)
            for (i in 0 until count) {
                val a = i / count.toFloat() * TURN
                val radius = (share * outline.radius(a) + (1 - share) * means[r]) * (1 + (wobble(a) - 1) * wobbliness)
                ring[i * 2] = outline.center.x + radius * cos(a)
                ring[i * 2 + 1] = outline.center.y + radius * sin(a)
            }
            ring
        }
    }
    return Frames(all, shape.parts.isNotEmpty())
}

private val Blobs by lazy { listOf(gamepad(), video(), note(), chat()).mapIndexed { i, shape -> frames(shape, 41 + i * 101) } }

private val Morph = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)

/** The four blobs scattered about the empty live box. Still and grey while it cannot be used. */
@Composable
fun BoxScope.LiveBlobs(moving: Boolean, narrow: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val grey = scheme.onSurface.copy(alpha = 0.08f)
    // Scattered about a tablet's wide screen. A phone's is tall and narrow: there they zigzag down it, in uneven sizes.
    val places = if (narrow) {
        listOf(0.70f to BiasAlignment(-1.2f, -0.88f), 0.46f to BiasAlignment(1.02f, -0.36f), 0.43f to BiasAlignment(-0.9f, 0.4f), 0.66f to BiasAlignment(1.18f, 1f))
    } else {
        listOf(0.40f to BiasAlignment(-1.03f, -0.88f), 0.25f to BiasAlignment(0.52f, -1.04f), 0.24f to BiasAlignment(-0.43f, 0.93f), 0.36f to BiasAlignment(1.06f, 0.63f))
    }
    Box(Modifier.matchParentSize()) {
        // Seconds for one round of morphing, where in it to start, and seconds for one rock.
        listOf(Triple(12, 1, 9), Triple(10, 3, 7), Triple(9, 5, 8), Triple(11, 7, 10)).forEachIndexed { i, (seconds, offset, rock) ->
            val color = if (moving) scheme.primary.copy(alpha = if (i == 1 || i == 2) 0.3f else 0.4f) else grey
            LiveBlob(Blobs[i], color, places[i].first, places[i].second, seconds, offset, rock, moving)
        }
    }
}

/** One blob: it morphs through its frames every [seconds] and rocks to and fro every [rock] seconds. */
@Composable
private fun BoxScope.LiveBlob(blob: Frames, color: Color, width: Float, corner: Alignment, seconds: Int, offset: Int, rock: Int, moving: Boolean) {
    // Screenshot tooling freezes the shapes too (MotionOverride).
    val animate = moving && !MotionOverride.still
    val phase = if (animate) {
        rememberInfiniteTransition(label = "morph").animateFloat(
            0f, blob.frames.size.toFloat(), infiniteRepeatable(tween(seconds * 1000, easing = LinearEasing), initialStartOffset = StartOffset(offset * 1000, StartOffsetType.FastForward)), label = "morph",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val lean = if (animate) {
        rememberInfiniteTransition(label = "rock").animateFloat(-6f, 6f, infiniteRepeatable(tween(rock * 500), RepeatMode.Reverse), label = "rock")
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val path = remember { Path() }
    Canvas(Modifier.align(corner).fillMaxWidth(width).aspectRatio(1f).graphicsLayer { rotationZ = lean.value }) {
        val at = phase.value
        val from = at.toInt() % blob.frames.size
        val to = (from + 1) % blob.frames.size
        val t = Morph.transform(at - at.toInt())
        // The panel draws these in a box from -8 to 108.
        val unit = size.width / 116f
        path.rewind()
        path.fillType = if (blob.nonZero) PathFillType.NonZero else PathFillType.EvenOdd
        blob.frames[from].forEachIndexed { r, ring ->
            val next = blob.frames[to][r]
            var i = 0
            while (i < ring.size) {
                val x = (ring[i] + (next[i] - ring[i]) * t + 8f) * unit
                val y = (ring[i + 1] + (next[i + 1] - ring[i + 1]) * t + 8f) * unit
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                i += 2
            }
            path.close()
        }
        drawPath(path, color)
    }
}
