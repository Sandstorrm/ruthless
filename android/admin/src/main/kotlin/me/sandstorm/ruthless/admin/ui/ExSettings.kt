package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Pieces the Settings screen and the notifications card needed that the shared kit (Expressive.kt) does not have yet.
// They could be promoted into the kit: ExErrorTonalButton, ExConnectedChoice and ExStrongBadge are not Settings-specific.

/** A tonal button in the error colors, for the actions that end something (Log out, Remove). Same shape morph and 56 dp height as the kit's buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExErrorTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 56.dp),
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
        contentPadding = ButtonDefaults.contentPaddingFor(56.dp),
        content = content,
    )
}

/**
 * Choose one of [options]: a connected button group, the lit option morphing to a rounder shape. [icon] gives an option a leading icon.
 * The buttons share the width, so keep the labels short.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExConnectedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ((T) -> ImageVector?)? = null,
) {
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val glyph = icon?.invoke(option)
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { if (it) onSelect(option) },
                modifier = Modifier.weight(1f).heightIn(min = if (glyph != null) 72.dp else 56.dp),
                enabled = enabled,
                shapes = shapes,
                // A step above the panels and sheets the group sits on, so the unlit buttons still read as buttons.
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            ) {
                // The icon sits over its label, so whole labels fit three abreast even with a large font.
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (glyph != null) Icon(glyph, contentDescription = null, Modifier.size(24.dp))
                    Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

/** A filled button in the error colors, for the one thing to do on an error panel. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExErrorButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 56.dp),
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        contentPadding = ButtonDefaults.contentPaddingFor(56.dp),
        content = content,
    )
}

/** The morphing loading indicator, held still when screenshots need a still screen ([MotionOverride]). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExSpinner(modifier: Modifier = Modifier) {
    if (MotionOverride.still) LoadingIndicator(progress = { 0.5f }, modifier = modifier) else LoadingIndicator(modifier)
}

/** The color that reads on a tone's [accent] (the accent is the stronger color of the family, so it needs the "on" color of that family). */
@Composable
fun Tone.onAccent(): Color = with(MaterialTheme.colorScheme) {
    when (this@onAccent) { Tone.Primary -> onPrimary; Tone.Secondary -> onSecondary; Tone.Tertiary -> onTertiary; Tone.Neutral -> surface }
}

/**
 * A shape badge in the tone's strong [accent] color, for icons that sit on a tonal card (a container-colored badge would vanish there).
 * [seed] picks the shape; [spin] turns the shape slowly, the icon stays upright.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExStrongBadge(seed: String, tone: Tone, modifier: Modifier = Modifier, size: Dp = 56.dp, spin: Boolean = false, content: @Composable () -> Unit) {
    val turn = if (spin) rememberTurn(24) else 0f
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { rotationZ = turn }.clip(shapeFor(seed).toShape()).background(tone.accent()))
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides tone.onAccent()) { content() }
    }
}
