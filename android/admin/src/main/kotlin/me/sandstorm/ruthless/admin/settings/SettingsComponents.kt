package me.sandstorm.ruthless.admin.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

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

/** Items joined into one list: 2 dp apart, big outer corners on the first and last, small ones between. */
@Composable
fun ConnectedGroup(modifier: Modifier = Modifier, build: GroupScope.() -> Unit) {
    val items = GroupScope().apply(build).items
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item ->
            val shape = groupShape(i, items.size)
            val color = MaterialTheme.colorScheme.surfaceContainer
            val inner: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = item.content)
            }
            if (item.onClick != null) Surface(onClick = item.onClick, shape = shape, color = color, modifier = Modifier.fillMaxWidth(), content = inner)
            else Surface(shape = shape, color = color, modifier = Modifier.fillMaxWidth(), content = inner)
        }
    }
}

/** A section heading above a group. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp))
}

/** A title with a line of explanation under it, and an optional [value] shown under both. */
@Composable
fun RowText(title: String, supporting: String? = null, value: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * A title, an explanation and a switch. The switch answers at once; [onChange] saves, and returns false when that failed, which
 * puts the switch back. [checked] is what the Server holds.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchRow(title: String, supporting: String?, checked: Boolean, onChange: suspend (Boolean) -> Boolean, enabled: Boolean = true) {
    var shown by remember(checked) { mutableStateOf(checked) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RowText(title, supporting, modifier = Modifier.weight(1f))
        Switch(
            checked = shown,
            onCheckedChange = { next ->
                shown = next
                busy = true
                scope.launch {
                    if (!onChange(next)) shown = !next
                    busy = false
                }
            },
            enabled = enabled && !busy,
            thumbContent = { Icon(if (shown) Icons.Filled.Check else Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(SwitchIconSize)) },
        )
    }
}

private val SwitchIconSize = 16.dp

/** Choose one of [options] with segmented buttons. [label] says what the choice is, for screen readers. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                enabled = enabled,
                label = { Text(label(option), maxLines = 1) },
            )
        }
    }
}

/**
 * A dialog for entering text: [content] holds the fields, [onConfirm] saves and returns an error message (shown in the dialog,
 * which stays open) or null (which closes it). [onClear] adds a red button on the left.
 */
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
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content(this, error) { error = null }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Button(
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
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text(confirmLabel)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onClear != null) TextButton(enabled = !busy, onClick = onClear) { Text("Clear", color = MaterialTheme.colorScheme.error) }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** A small status chip. [tone] picks its colors. */
enum class ChipTone { Neutral, Good, Warn }

@Composable
fun StatusChip(text: String, tone: ChipTone = ChipTone.Neutral, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        ChipTone.Neutral -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        ChipTone.Good -> scheme.primaryContainer to scheme.onPrimaryContainer
        ChipTone.Warn -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Surface(modifier, shape = RoundedCornerShape(8.dp), color = bg, contentColor = fg) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
