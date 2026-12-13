package me.sandstorm.ruthless.admin.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import me.sandstorm.ruthless.admin.ui.ExSpinner
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExConnectedChoice
import me.sandstorm.ruthless.admin.ui.ExErrorTonalButton
import me.sandstorm.ruthless.admin.ui.ExStrongBadge
import me.sandstorm.ruthless.admin.ui.ExSwitch
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.fadingEdges
import me.sandstorm.ruthless.admin.ui.onContainer

import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.springPress
import me.sandstorm.ruthless.admin.ui.DockText

/** The big outer and small inner corners of Material 3 Expressive's connected list. */
val OuterCorner = 28.dp
val InnerCorner = 4.dp

/** The shape of item [index] of [count] in a connected group: big corners at the group's ends, small where items meet. */
fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) OuterCorner else InnerCorner
    val bottom = if (index == count - 1) OuterCorner else InnerCorner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

class GroupScope {
    internal class Item(val onClick: (() -> Unit)?, val content: @Composable ColumnScope.() -> Unit)

    internal val items = mutableListOf<Item>()

    /** One item of the group. With [onClick] the whole item is a button. */
    fun row(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
        items += Item(onClick, content)
    }
}

/** The panel color of rows and cards that sit on a [SettingsSection]: a soft step away from the tone, in light and dark. */
@Composable
fun rowColor(): Color = with(MaterialTheme.colorScheme) { if (surface.luminance() < 0.5f) surfaceContainer else surfaceContainerLowest }

/**
 * The container and content colors of a section in [tone]. Some wallpapers give a dark theme a very light container (a
 * pale yellow tertiary), which glares as a block this big, so such a one is mixed down into the surface.
 */
@Composable
fun sectionColors(tone: Tone): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val container = if (tone == Tone.Neutral) scheme.surfaceContainerHighest else tone.container()
    val glaring = scheme.surface.luminance() < 0.5f && container.luminance() > 0.25f
    return if (glaring) lerp(container, scheme.surface, 0.72f) to scheme.onSurface else container to tone.onContainer()
}

/**
 * Items joined into one list: 2 dp apart, big outer corners on the first and last, small ones between. The rows are panels,
 * made to sit on a [SettingsSection]. Rows that come and go slide the list open and shut with a spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedGroup(modifier: Modifier = Modifier, build: GroupScope.() -> Unit) {
    val items = GroupScope().apply(build).items
    Column(modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item ->
            val shape = groupShape(i, items.size)
            val color = rowColor()
            val inner: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = item.content)
            }
            if (item.onClick != null) {
                val interaction = remember { MutableInteractionSource() }
                Surface(
                    onClick = item.onClick, shape = shape, color = color, contentColor = MaterialTheme.colorScheme.onSurface,
                    interactionSource = interaction, modifier = Modifier.fillMaxWidth().springPress(interaction, 0.98f), content = inner,
                )
            } else {
                Surface(shape = shape, color = color, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth(), content = inner)
            }
        }
    }
}

/**
 * A group of settings: a color-blocked container in [tone] with a big strong badge carrying the group's [icon], its [title]
 * large and bold, and [content] under them (usually a [ConnectedGroup]). The container sizes itself with a spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsSection(title: String, icon: ImageVector, tone: Tone, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val (container, onContainer) = sectionColors(tone)
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp), color = container, contentColor = onContainer) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ExStrongBadge(title, tone) { Icon(icon, contentDescription = null, Modifier.size(28.dp)) }
                Text(title, style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            content()
        }
    }
}

/** A title with a line of explanation under it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RowText(title: String, supporting: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold)
        if (supporting != null) DockText(supporting, MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A setting that is edited in a sheet: its name, what it is set to in big type, the explanation, and a pencil saying it can be changed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ValueRow(title: String, value: String, supporting: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Edit, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        // The full width, so a long address or email does not break in odd places; a very long one steps down a size.
        Text(
            value,
            style = if (value.length > 24) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.headlineSmallEmphasized,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A title beside a switch with the explanation across the full width under them. Only the switch flips it, since it saves at once.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ToggleRow(title: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExSwitch(checked = checked, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = title }, enabled = enabled)
        }
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A title, an explanation and a switch. The switch answers at once; [onChange] saves, and returns false when that failed, which
 * puts the switch back. [checked] is what the Server holds.
 */
@Composable
fun SwitchRow(title: String, supporting: String?, checked: Boolean, onChange: suspend (Boolean) -> Boolean, enabled: Boolean = true) {
    var shown by remember(checked) { mutableStateOf(checked) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ToggleRow(
        title, supporting, shown,
        onChange = { next ->
            shown = next
            busy = true
            scope.launch {
                if (!onChange(next)) shown = !next
                busy = false
            }
        },
        enabled = enabled && !busy,
    )
}

/** Choose one of [options] with a connected button group. [icon] gives an option a leading icon. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ((T) -> ImageVector?)? = null) {
    ExConnectedChoice(options, selected, label, onSelect, modifier, enabled, icon)
}

/**
 * The settings' bottom sheet: a badge with [icon] beside a big [title], [content] that scrolls, and [actions] pinned under it
 * so the main button stays above the keyboard. While [locked] (a save is running) the sheet cannot be swiped away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsSheet(
    title: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    locked: Boolean = false,
    actions: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isLocked by rememberUpdatedState(locked)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !isLocked })
    val scope = rememberCoroutineScope()
    // For the sheet's own buttons: slides it away, then takes it off.
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = { if (!isLocked) onDismiss() },
        sheetState = state,
        shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val scroll = rememberScrollState()
            Column(Modifier.weight(1f, fill = false).fadingEdges(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ExStrongBadge(title, Tone.Primary) { Icon(icon, contentDescription = null, Modifier.size(28.dp)) }
                    Text(title, style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                content()
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions(close) }
        }
    }
}

/**
 * A sheet for entering something: [content] holds the fields, [onConfirm] saves and returns an error message (shown in the
 * sheet, which stays open) or null (which closes it). [onClear] adds a red button beside Cancel.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EntrySheet(
    title: String,
    icon: ImageVector,
    confirmLabel: String = "Save",
    confirmEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> String?,
    onClear: (() -> Unit)? = null,
    content: @Composable ColumnScope.(error: String?, clearError: () -> Unit) -> Unit,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsSheet(
        title, icon, onDismiss, locked = busy,
        actions = { close ->
            error?.let {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            ExButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = confirmEnabled && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val message = onConfirm()
                        busy = false
                        if (message == null) close() else error = message
                    }
                },
            ) {
                if (busy) ExSpinner(Modifier.size(28.dp))
                else Text(confirmLabel, style = MaterialTheme.typography.titleMediumEmphasized)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onClear != null) ExErrorTonalButton(enabled = !busy, onClick = onClear, modifier = Modifier.weight(1f)) { Text("Clear") }
                ExTonalButton(enabled = !busy, onClick = close, modifier = Modifier.weight(1f)) { Text("Cancel") }
            }
        },
    ) {
        content(this, error) { error = null }
    }
}

/** A small status chip. [tone] picks its colors. */
enum class ChipTone { Neutral, Good, Warn }

/** A pill with a dot in the chip's own color; the colors ease over when the status changes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatusChip(text: String, tone: ChipTone = ChipTone.Neutral, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        ChipTone.Neutral -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        ChipTone.Good -> scheme.primaryContainer to scheme.onPrimaryContainer
        ChipTone.Warn -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    val container by animateColorAsState(bg, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "chip")
    Surface(modifier, shape = CircleShape, color = container, contentColor = fg) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(fg, CircleShape))
            Text(text, style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}
