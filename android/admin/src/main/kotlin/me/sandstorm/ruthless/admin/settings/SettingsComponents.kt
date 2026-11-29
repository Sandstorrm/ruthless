package me.sandstorm.ruthless.admin.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExConnectedChoice
import me.sandstorm.ruthless.admin.ui.ExStrongBadge
import me.sandstorm.ruthless.admin.ui.ExSwitch
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.SectionTitle
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.springPress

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

/**
 * Items joined into one list: 2 dp apart, big outer corners on the first and last, small ones between. The rows are light
 * panels, made to sit on a [SettingsSection]. Rows that come and go slide the list open and shut with a spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedGroup(modifier: Modifier = Modifier, build: GroupScope.() -> Unit) {
    val items = GroupScope().apply(build).items
    Column(modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item ->
            val shape = groupShape(i, items.size)
            val color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
            val inner: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), content = item.content)
                    if (item.onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
 * A group of settings: a tonal container with a big strong badge carrying the group's [icon], its [title] in the emphasized
 * style, and [content] under them (usually a [ConnectedGroup]). The container sizes itself with a spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsSection(title: String, icon: ImageVector, tone: Tone, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    ExpressiveCard(modifier.fillMaxWidth(), tone = tone, corner = 40.dp, contentPadding = PaddingValues(12.dp)) {
        Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExStrongBadge(title, tone) { Icon(icon, contentDescription = null, Modifier.size(28.dp)) }
                SectionTitle(title, Modifier.weight(1f))
            }
            content()
        }
    }
}

/** A title with a line of explanation under it, and an optional [value] shown under both. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RowText(title: String, supporting: String? = null, value: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (value != null) Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    }
}

/** A title, an explanation and a switch; the whole row toggles, and a screen reader reads it as one switch. */
@Composable
fun ToggleRow(title: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RowText(title, supporting, modifier = Modifier.weight(1f))
        ExSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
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
 * A dialog for entering text: [content] holds the fields, [onConfirm] saves and returns an error message (shown in the dialog,
 * which stays open) or null (which closes it). [onClear] adds a red button on the left.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EntryDialog(
    title: String,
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
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(40.dp),
        title = { Text(title, style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                content(this, error) { error = null }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            ExButton(
                enabled = confirmEnabled && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val message = onConfirm()
                        busy = false
                        if (message == null) onDismiss() else error = message
                    }
                },
            ) {
                if (busy) LoadingIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary)
                else Text(confirmLabel)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onClear != null) ExTextButton(enabled = !busy, onClick = onClear) { Text("Clear", color = MaterialTheme.colorScheme.error) }
                ExTextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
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
