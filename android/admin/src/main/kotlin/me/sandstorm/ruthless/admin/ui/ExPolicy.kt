package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Pieces the Policy editor needed that the kit (Expressive.kt) does not have yet. Candidates to promote: ExSegmentedGroup (every
// "pick one of a few" in the app), ExFilterChip, springInOnce (a list item that arrives with a spring the first time only) and
// ExFloatingBar (a bar that springs in when there is something to confirm).

/** One option of an [ExSegmentedGroup]. [danger] lights it in the error color while selected (a Block choice). */
data class ExSegment<T>(val value: T, val label: String, val enabled: Boolean = true, val danger: Boolean = false)

/**
 * Connected toggle buttons: one lit option, the lit one morphing to a pill with a check, the outer ends rounded and the inner
 * corners small, as in the Expressive connected button group. With [value] null no option is lit. Reads as a radio group.
 * (The library's `ButtonGroup` only takes its overflow DSL in this version, so the row is laid out here with its shapes.)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExSegmentedGroup(segments: List<ExSegment<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // A check needs room; with four options on a phone the lit pill alone says it.
        val roomForCheck = maxWidth / segments.size.coerceAtLeast(1) >= 104.dp
        Row(
            Modifier.fillMaxWidth().selectableGroup().then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            segments.forEachIndexed { i, seg ->
                val selected = seg.value == value
                val shapes = when {
                    i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    i == segments.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                val colors = ToggleButtonDefaults.colors(
                    containerColor = scheme.surfaceContainerLowest.copy(alpha = 0.7f),
                    contentColor = scheme.onSurfaceVariant,
                    disabledContainerColor = scheme.onSurface.copy(alpha = 0.08f),
                    disabledContentColor = scheme.onSurface.copy(alpha = 0.38f),
                    checkedContainerColor = if (seg.danger) scheme.error else scheme.primary,
                    checkedContentColor = if (seg.danger) scheme.onError else scheme.onPrimary,
                )
                ToggleButton(
                    checked = selected,
                    onCheckedChange = { if (it) onChange(seg.value) },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).semantics { role = Role.RadioButton; stateDescription = if (selected) "Selected" else "Not selected" },
                    enabled = seg.enabled,
                    shapes = shapes,
                    colors = colors,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 8.dp),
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
 * A filter chip that morphs: its corners go from a soft square to a pill as it is lit, with a spring, and it carries an optional
 * [count] in emphasized type. Big enough to hit (44 dp).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExFilterChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier, count: Int? = null, enabled: Boolean = true) {
    val corner by animateDpAsState(if (selected) 22.dp else 12.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "chip-corner")
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        selected = selected, onClick = onClick, enabled = enabled, interactionSource = interaction,
        modifier = modifier.springPress(interaction),
        shape = RoundedCornerShape(corner),
        color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLowest.copy(alpha = 0.7f),
        contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
    ) {
        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                selected,
                enter = expandHorizontally(spring(0.6f, Spring.StiffnessMediumLow)) + fadeIn(),
                exit = shrinkHorizontally(spring(stiffness = Spring.StiffnessMedium)) + fadeOut(),
            ) {
                Row { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
            }
            Text(label, style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge)
            if (count != null) Text(count.toString(), style = MaterialTheme.typography.titleSmallEmphasized, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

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
        if (!seen) {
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
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AnimatedCount(count: Int, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLargeEmphasized, color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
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
 * [visible]. It is a big rounded tonal bar with a shadow; put its buttons in [content].
 */
@Composable
fun ExFloatingBar(visible: Boolean, modifier: Modifier = Modifier, fromTop: Boolean = false, container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primaryContainer, content: @Composable RowScope.() -> Unit) {
    val springIn = spring<Float>(0.6f, Spring.StiffnessMediumLow)
    AnimatedVisibility(
        visible, modifier,
        enter = (if (fromTop) expandVertically(spring(0.65f, Spring.StiffnessMediumLow)) else slideInVertically(spring(0.6f, Spring.StiffnessMediumLow)) { it }) + scaleIn(springIn, initialScale = 0.85f) + fadeIn(),
        exit = (if (fromTop) shrinkVertically(spring(stiffness = Spring.StiffnessMedium)) else slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it }) + scaleOut(targetScale = 0.9f) + fadeOut(),
    ) {
        Surface(
            Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(36.dp), color = container, contentColor = MaterialTheme.colorScheme.contentColorFor(container),
            shadowElevation = 10.dp, tonalElevation = 2.dp,
        ) {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}
