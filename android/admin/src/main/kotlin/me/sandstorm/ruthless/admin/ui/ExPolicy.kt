package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Pieces the Policy editor needed that the kit (Expressive.kt) does not have yet. Candidates to promote: ExSegmentedGroup (every
// "pick one of a few" in the app), ExGroup/ExTile (connected list groups), ExCountFilter, ExSoftTextField, the status colors,
// springInOnce (a list item that arrives with a spring the first time only) and ExFloatingBar.

// ---- status colors -----------------------------------------------------------------------------------------------

/** The container and text color of a status. The panel's `--ok-container` is not a Material role, so its tones are written out here. */
data class StatusColors(val container: Color, val onContainer: Color)

/** Whether the app is drawn dark, which can differ from the phone (Settings > Appearance). */
@Composable
fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Allow: the panel's green (hue 145). */
@Composable
fun okColors(): StatusColors = if (isDarkScheme()) StatusColors(Color(0xFF1E511E), Color(0xFFB8F1AD)) else StatusColors(Color(0xFF9CD593), Color(0xFF002203))

/** Block and errors. */
@Composable
fun denyColors(): StatusColors = with(MaterialTheme.colorScheme) {
    // In light, the pale error container hardly differs from an unpicked white button, so it is deepened a little.
    StatusColors(if (isDarkScheme()) errorContainer else error.copy(alpha = 0.24f).compositeOver(errorContainer), onErrorContainer)
}

// ---- connected groups --------------------------------------------------------------------------------------------

/**
 * A connected list group, as in Android 16's settings: tiles with small inner corners and a thin gap, the whole group
 * clipped to big outer corners. Put [ExTile]s in it; tiles may come and go, the group springs to its new height.
 */
@Composable
fun ExGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)).clip(RoundedCornerShape(28.dp)),
        verticalArrangement = Arrangement.spacedBy(3.dp), content = content,
    )
}

/**
 * The color of a tile in [tone]: the tone's accent washed over the page. The accents are equally light in every family (a
 * dynamic scheme's containers are not), so text on a tile stays readable in both themes whatever the wallpaper.
 */
@Composable
fun Tone.tileColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (this == Tone.Neutral) scheme.surfaceContainer else accent().copy(alpha = if (isDarkScheme()) 0.17f else 0.12f).compositeOver(scheme.surface)
}

/** One tile of an [ExGroup], tinted in [tone]. */
@Composable
fun ExTile(tone: Tone, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp), color = tone.tileColor(), contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** The color of an unpicked control (a toggle, a field) that sits on a tile or card: it has to stand out in both themes. */
@Composable
fun controlColor(): Color = if (isDarkScheme()) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLowest

// ---- fields ------------------------------------------------------------------------------------------------------

/** A filled, soft text field: no outline and no underline, big round corners. */
@Composable
fun ExSoftTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    suffix: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    interactionSource: MutableInteractionSource? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, isError = isError, singleLine = true,
        placeholder = placeholder?.let { { Text(it, maxLines = 1) } }, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        suffix = suffix?.let { { Text(it) } }, keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation, textStyle = textStyle, interactionSource = interactionSource,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container, unfocusedContainerColor = container,
            disabledContainerColor = container.copy(alpha = 0.5f), errorContainerColor = scheme.errorContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
        ),
    )
}

// ---- choices -----------------------------------------------------------------------------------------------------

/**
 * One option of an [ExSegmentedGroup]. While selected it is lit in [lit] / [onLit] (Allow green, Block red ...); left
 * unspecified, the primary color.
 */
data class ExSegment<T>(val value: T, val label: String, val enabled: Boolean = true, val lit: Color = Color.Unspecified, val onLit: Color = Color.Unspecified)

/**
 * Connected toggle buttons: one lit option, the lit one morphing to a pill (with a check when there is room), the outer ends
 * rounded and the inner corners small, as in the Expressive connected button group. With [value] null no option is lit.
 * Reads as a radio group. (The library's `ButtonGroup` only takes its overflow DSL in this version, so the row is laid out
 * here with its shapes.)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExSegmentedGroup(segments: List<ExSegment<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // A check needs room beside the label; without it the lit pill alone says it (four options on a phone, long labels).
        val each = maxWidth / segments.size.coerceAtLeast(1)
        val fontScale = LocalDensity.current.fontScale
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup()
                .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            segments.forEachIndexed { i, seg ->
                val selected = seg.value == value
                val roomForCheck = each >= (40 + seg.label.length * 7 * fontScale).dp
                val shapes = when {
                    i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    i == segments.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                val colors = ToggleButtonDefaults.colors(
                    containerColor = controlColor(),
                    contentColor = scheme.onSurfaceVariant,
                    disabledContainerColor = scheme.onSurface.copy(alpha = 0.08f),
                    disabledContentColor = scheme.onSurface.copy(alpha = 0.38f),
                    checkedContainerColor = seg.lit.takeOrElse { scheme.primary },
                    checkedContentColor = seg.onLit.takeOrElse { scheme.onPrimary },
                )
                ToggleButton(
                    checked = selected,
                    onCheckedChange = { if (it) onChange(seg.value) },
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                        .semantics { role = Role.RadioButton; stateDescription = if (selected) "Selected" else "Not selected" },
                    enabled = seg.enabled,
                    shapes = shapes,
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    AnimatedVisibility(
                        selected && roomForCheck,
                        enter = expandHorizontally(spring(0.6f, Spring.StiffnessMediumLow)) + fadeIn(),
                        exit = shrinkHorizontally(spring(stiffness = Spring.StiffnessMedium)) + fadeOut(),
                    ) {
                        Row { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                    }
                    Text(
                        seg.label, style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * A filter that is also its count: a big number over its name. The picked one fills with [lit] and morphs from a soft square
 * to a pill. Put them side by side in a row.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExCountFilter(selected: Boolean, onClick: () -> Unit, label: String, count: Int, lit: StatusColors, modifier: Modifier = Modifier) {
    val corner by animateDpAsState(if (selected) 36.dp else 16.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "count-corner")
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        selected = selected, onClick = onClick, interactionSource = interaction, modifier = modifier.springPress(interaction, 0.94f),
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (selected) lit.container else scheme.surfaceContainerHigh,
        contentColor = if (selected) lit.onContainer else scheme.onSurfaceVariant,
    ) {
        Column(Modifier.heightIn(min = 76.dp).padding(horizontal = 2.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            AnimatedCount(count, style = MaterialTheme.typography.headlineMediumEmphasized.copy(fontWeight = FontWeight.Bold))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
}

// ---- motion ------------------------------------------------------------------------------------------------------

private val arrived = HashSet<String>()

/** Forgets which items have arrived, so the next time the screen is shown they spring in again. */
fun resetArrivals() = synchronized(arrived) { arrived.clear() }

/**
 * Like [springIn], but only the first time an item with this [key] is composed: a lazy list composes items again each time they
 * scroll back into view, and replaying the arrival then looks like flicker.
 */
@Composable
fun Modifier.springInOnce(key: String, index: Int = 0): Modifier {
    val seen = remember(key) { synchronized(arrived) { !arrived.add(key) } }
    val a = remember(key) { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(key) {
        if (a.value < 1f) {
            delay((index.coerceAtMost(8) * 40).toLong())
            a.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    return graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f); scaleX = 0.92f + 0.08f * v; scaleY = 0.92f + 0.08f * v; translationY = (1f - v) * 40f
    }
}

/** A number that rolls to its new value with a spring: up when it grows, down when it shrinks. */
@Composable
fun AnimatedCount(count: Int, modifier: Modifier = Modifier, style: TextStyle = TextStyle.Default, color: Color = Color.Unspecified) {
    AnimatedContent(
        targetState = count, modifier = modifier, label = "count",
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(spring(0.55f, Spring.StiffnessMedium)) { if (up) it else -it } + fadeIn()) togetherWith
                (slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { if (up) -it else it } + fadeOut())
        },
    ) { n -> Text(n.toString(), style = style, color = color) }
}

/**
 * A floating bar that springs in (from the bottom edge, or from the top with [fromTop], growing the space it takes) while
 * [visible]. It is a big rounded tonal pill with a shadow; put its content in [content].
 */
@Composable
fun ExFloatingBar(visible: Boolean, modifier: Modifier = Modifier, fromTop: Boolean = false, container: Color = MaterialTheme.colorScheme.primaryContainer, onContainer: Color = MaterialTheme.colorScheme.onPrimaryContainer, content: @Composable RowScope.() -> Unit) {
    val springIn = spring<Float>(0.6f, Spring.StiffnessMediumLow)
    AnimatedVisibility(
        visible, modifier,
        enter = (if (fromTop) expandVertically(spring(0.65f, Spring.StiffnessMediumLow)) else slideInVertically(spring(0.6f, Spring.StiffnessMediumLow)) { it }) + scaleIn(springIn, initialScale = 0.85f) + fadeIn(),
        exit = (if (fromTop) shrinkVertically(spring(stiffness = Spring.StiffnessMedium)) else slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it }) + scaleOut(targetScale = 0.9f) + fadeOut(),
    ) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(40.dp), color = container, contentColor = onContainer,
            shadowElevation = 10.dp,
        ) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}
