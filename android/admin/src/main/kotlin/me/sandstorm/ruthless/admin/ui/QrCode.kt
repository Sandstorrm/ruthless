package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Modules of white around the code. The spec asks for four, and the setup wizard's camera is the fussiest reader. */
private const val QUIET = 4

/** The code is always dark on white, in both themes: a scanner pointed at a dark-mode monitor needs that. */
private val DARK = Color.Black
private val LIGHT = Color.White

/** What gets drawn, in module units: the dots (and eyes), and the finder rings, which need even-odd filling. */
private class QrShapes(val dots: Path, val rings: Path)

/** Round dots and a rounded eye in each corner, or square modules when [plain]. */
private fun QrModules.shapes(plain: Boolean): QrShapes {
    val dots = Path()
    val rings = Path().apply { fillType = PathFillType.EvenOdd }
    if (plain) {
        for (y in 0 until size) for (x in 0 until size) if (this[x, y]) dots.addRect(Rect(x + 0f, y + 0f, x + 1f, y + 1f))
        return QrShapes(dots, rings)
    }
    val corners = listOf(0 to 0, size - 7 to 0, 0 to size - 7)
    fun inFinder(x: Int, y: Int) = corners.any { (fx, fy) -> x in fx until fx + 7 && y in fy until fy + 7 }
    for (y in 0 until size) for (x in 0 until size) {
        if (this[x, y] && !inFinder(x, y)) dots.addRoundRect(RoundRect(x + 0.05f, y + 0.05f, x + 0.95f, y + 0.95f, CornerRadius(0.42f)))
    }
    // Each finder is a ring (even-odd, so the middle is open) with a rounded block in the middle. The corners stay nearly
    // square: stronger rounding stopped a decoder reading the panel's code.
    corners.forEach { (x, y) ->
        rings.addRoundRect(RoundRect(x + 0f, y + 0f, x + 7f, y + 7f, CornerRadius(0.6f)))
        rings.addRoundRect(RoundRect(x + 1f, y + 1f, x + 6f, y + 6f, CornerRadius(0.3f)))
        dots.addRoundRect(RoundRect(x + 2f, y + 2f, x + 5f, y + 5f, CornerRadius(0.5f)))
    }
    return QrShapes(dots, rings)
}

/**
 * Draws [text] as a QR code (like the panel's `qr-code.tsx`): round dots and rounded eyes, or with [plain] square
 * modules at the lowest error correction, drawn larger, for the long setup wizard code. Always dark modules on a white
 * tile so it scans from a screen in either theme.
 */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, plain: Boolean = false, contentDescription: String = "QR code") {
    val code = remember(text, plain) { encodeQr(text, plain) }
    val shapes = remember(code, plain) { code.shapes(plain) }
    val total = code.size + 2 * QUIET
    Canvas(
        modifier
            .widthIn(max = if (plain) 368.dp else 256.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(24.dp))
            .background(LIGHT)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val cell = size.width / total
        withTransform({
            translate(QUIET * cell, QUIET * cell)
            scale(cell, cell, pivot = Offset.Zero)
        }) {
            drawPath(shapes.dots, DARK)
            drawPath(shapes.rings, DARK)
        }
    }
}
