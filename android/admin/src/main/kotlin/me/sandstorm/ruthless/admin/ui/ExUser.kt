package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Pieces the User page needs that the kit lacks. They could be promoted into Expressive.kt.

/**
 * A card in an arbitrary [container] color (for the solid, error and warning cards the kit's [Tone]s do not cover): the same
 * big corners as [ExpressiveCard]; with [onClick] it bounces on press.
 */
@Composable
fun ColorCard(
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(32.dp),
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit,
) {
    if (onClick == null) {
        Surface(modifier, shape = shape, color = container, contentColor = onContainer) { Box(Modifier.padding(contentPadding)) { content() } }
    } else {
        val interaction = remember { MutableInteractionSource() }
        Surface(onClick, modifier.springPress(interaction), shape = shape, color = container, contentColor = onContainer, interactionSource = interaction) {
            Box(Modifier.padding(contentPadding)) { content() }
        }
    }
}

/** The corners of item [index] of [count] in a connected list group: big outer corners, small ones where items meet. */
fun groupShape(index: Int, count: Int, outer: Dp = 28.dp, inner: Dp = 6.dp): RoundedCornerShape {
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** The gap between the items of a connected list group. */
val GroupGap = 3.dp

/** One row of a connected list group ([index] of [count]), the full width, optionally tappable. */
@Composable
fun GroupItem(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    content: @Composable () -> Unit,
) = ColorCard(color, contentColor, modifier.fillMaxWidth(), onClick, groupShape(index, count), contentPadding, content)

/**
 * The shapes of button [index] of [count] in a connected button group (small gap, rounded outer ends, squarer inner corners
 * that round fully while pressed). Pair with `Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)`.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun connectedButtonShapes(index: Int, count: Int): ButtonShapes = when {
    count <= 1 -> ButtonDefaults.shapes()
    index == 0 -> ButtonDefaults.shapes(ButtonGroupDefaults.connectedLeadingButtonShape, ButtonGroupDefaults.connectedLeadingButtonPressShape)
    index == count - 1 -> ButtonDefaults.shapes(ButtonGroupDefaults.connectedTrailingButtonShape, ButtonGroupDefaults.connectedTrailingButtonPressShape)
    else -> ButtonDefaults.shapes(RoundedCornerShape(8.dp), ButtonGroupDefaults.connectedMiddleButtonPressShape)
}

/**
 * [ShapeAvatar] at hero size: the same shape and tone for the same name, in the tone's strong color, with a letter that grows
 * with it, turning slowly (still when [MotionOverride.still]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BigAvatar(name: String, size: Dp, modifier: Modifier = Modifier) {
    val tone = toneAt(name.hashCode() and 0x7fffffff)
    val onAccent = with(MaterialTheme.colorScheme) {
        when (tone) { Tone.Primary -> onPrimary; Tone.Secondary -> onSecondary; Tone.Tertiary -> onTertiary; Tone.Neutral -> surface }
    }
    val turn = rememberTurn(30)
    val letter = with(LocalDensity.current) { (size * 0.42f).toSp() }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { rotationZ = turn }.clip(shapeFor(name).toShape()).background(tone.accent()))
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.displayLargeEmphasized.copy(fontSize = letter, lineHeight = letter), fontWeight = FontWeight.Black, color = onAccent)
    }
}
