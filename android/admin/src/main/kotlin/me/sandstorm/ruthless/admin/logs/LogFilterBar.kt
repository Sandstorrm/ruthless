package me.sandstorm.ruthless.admin.logs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.springPress

/** One choice of a filter: [value] goes into the query (null is "all"), [label] is what the menu says. */
data class FilterOption(val value: String?, val label: String, val picture: FilterPicture = FilterPicture.None)

/** What a choice is drawn with in the sheet: an event type's badge, a User's shape avatar, or a device or clock on a shape. */
enum class FilterPicture { None, Event, User, Device, Time }

/** One filter of the bar: a User, a device, an event type or a time range. [options] starts with the "all" choice, whose value is null. */
data class FilterSpec(val title: String, val options: List<FilterOption>, val selected: String?, val onSelect: (String?) -> Unit) {
    /** The chosen option's label, or null when it is "all" (or not in the list yet). */
    val selectedLabel: String? get() = if (selected == null) null else options.firstOrNull { it.value == selected }?.label
}

/**
 * The filters of the Logs list: a search field and a button for each filter, all of them on screen at any font size (a
 * two by two grid on a phone, one wrapping row on a tablet, [wide]). A button changes shape and color when a choice is
 * active and opens a bottom sheet with big rounded choices; a choice applies at once. Reset appears beside the search.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LogFilterBar(
    filters: List<FilterSpec>,
    text: String,
    onText: (String) -> Unit,
    active: Boolean,
    onReset: () -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf<FilterSpec?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchField(text, onText, Modifier.weight(1f))
            AnimatedVisibility(
                active,
                enter = expandHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
                exit = shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
            ) {
                FilledTonalIconButton(onClick = onReset, shapes = IconButtonDefaults.shapes(), modifier = Modifier.padding(start = 8.dp).size(60.dp)) {
                    Icon(Icons.Filled.FilterAltOff, contentDescription = "Reset")
                }
            }
        }
        if (wide) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in filters) FilterToggle(f) { open = f }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (pair in filters.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (f in pair) FilterToggle(f, Modifier.weight(1f)) { open = f }
                    }
                }
            }
        }
        // The sheet shows the filter as it is now, so a choice made in it ticks at once.
        open?.let { shown -> filters.firstOrNull { it.title == shown.title }?.let { current -> FilterSheet(current, onDismiss = { open = null }) } }
    }
}

/** A filter as a toggle button: round when "all", a squarer shape and a filled color when a choice is active. It morphs between them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilterToggle(spec: FilterSpec, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    ToggleButton(
        checked = spec.selected != null,
        onCheckedChange = { onOpen() },
        shapes = ToggleButtonDefaults.shapesFor(48.dp),
        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
        contentPadding = PaddingValues(start = 18.dp, end = 12.dp),
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        Text(spec.selectedLabel ?: spec.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.padding(start = 4.dp))
    }
}

/** The search field, a tall filled pill like Material's search bar: applies as you type, and by the keyboard's search key. */
@Composable
fun SearchField(text: String, onText: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus: FocusManager = LocalFocusManager.current
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        value = text,
        onValueChange = onText,
        modifier = modifier.defaultMinSize(minHeight = 60.dp),
        singleLine = true,
        placeholder = { Text("Search events") },
        leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.padding(start = 8.dp)) },
        trailingIcon = if (text.isEmpty()) null else {
            { IconButton(onClick = { onText("") }, modifier = Modifier.padding(end = 4.dp)) { Icon(Icons.Filled.Close, contentDescription = "Clear search") } }
        },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container, unfocusedContainerColor = container,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

/** A phone's filter: a bottom sheet with big rounded choices as one connected list, the chosen one in the primary color. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilterSheet(spec: FilterSpec, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(spec.title, style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = 12.dp))
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            itemsIndexed(spec.options, key = { _, o -> o.value ?: "" }) { i, o ->
                OptionRow(o, selected = o.value == spec.selected, index = i, count = spec.options.size) { spec.onSelect(o.value); onDismiss() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OptionRow(option: FilterOption, selected: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().springPress(interaction, 0.98f),
        shape = if (selected) RoundedCornerShape(28.dp) else groupShape(index, count),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
    ) {
        val value = option.value
        val pictured = value != null && option.picture != FilterPicture.None
        Row(
            Modifier.defaultMinSize(minHeight = 64.dp).padding(start = if (pictured) 14.dp else 24.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (value != null && option.picture == FilterPicture.Event) EventBadge(lookOfType(value), size = 40.dp, solid = selected)
            if (value != null && option.picture == FilterPicture.User) ShapeAvatar(option.label, size = 40.dp)
            if (value != null && option.picture == FilterPicture.Device) {
                ShapeBadge(value, Tone.Secondary, size = 40.dp) { Icon(Icons.Filled.Devices, contentDescription = null, tint = Tone.Secondary.onContainer(), modifier = Modifier.size(20.dp)) }
            }
            if (value != null && option.picture == FilterPicture.Time) {
                ShapeBadge(value, Tone.Tertiary, size = 40.dp) { Icon(Icons.Filled.Schedule, contentDescription = null, tint = Tone.Tertiary.onContainer(), modifier = Modifier.size(20.dp)) }
            }
            Text(
                option.label,
                style = if (selected) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Surface(Modifier.size(32.dp), shape = CircleShape, color = scheme.primary, contentColor = scheme.onPrimary) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}
