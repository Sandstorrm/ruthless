package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Pieces the User page needs that the kit lacks. They could be promoted into Expressive.kt.

/**
 * A card in an arbitrary [container] color (for the error and warning cards the kit's [Tone]s do not cover): the same
 * 32 dp corners as [ExpressiveCard], without the press bounce.
 */
@Composable
fun ColorCard(
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    corner: Dp = 32.dp,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit,
) {
    Surface(modifier, shape = RoundedCornerShape(corner), color = container, contentColor = onContainer) {
        androidx.compose.foundation.layout.Box(Modifier.padding(contentPadding)) { content() }
    }
}

/** A card in the theme's error colors: for things that delete or warn. */
@Composable
fun ErrorCard(modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(20.dp), content: @Composable () -> Unit) =
    ColorCard(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, modifier, contentPadding = contentPadding, content = content)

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
