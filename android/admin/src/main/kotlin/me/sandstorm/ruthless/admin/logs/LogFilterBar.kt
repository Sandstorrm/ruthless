package me.sandstorm.ruthless.admin.logs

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.springPress

/** One choice of a filter: [value] goes into the query (null is "all"), [label] is what the menu says. */
data class FilterOption(val value: String?, val label: String)

/** One filter of the bar: a User, a device, an event type or a time range. [options] starts with the "all" choice, whose value is null. */
data class FilterSpec(val title: String, val options: List<FilterOption>, val selected: String?, val onSelect: (String?) -> Unit) {
    /** The chosen option's label, or null when it is "all" (or not in the list yet). */
    val selectedLabel: String? get() = if (selected == null) null else options.firstOrNull { it.value == selected }?.label
}

/**
 * The filters of the Logs list: a search field over a row of filter buttons. A button changes shape when a choice is active
 * and opens a bottom sheet with big rounded choices; a choice applies at once. On a tablet ([wide]) the buttons wrap
 * instead of scrolling.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchField(text, onText, Modifier.fillMaxWidth())
        if (wide) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                for (f in filters) FilterToggle(f) { open = f }
                if (active) ResetButton(onReset)
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(0.dp), verticalAlignment = Alignment.CenterVertically) {
                items(filters, key = { it.title }) { f -> FilterToggle(f) { open = f } }
                if (active) item(key = "reset") { ResetButton(onReset) }
            }
        }
        // The sheet shows the filter as it is now, so a choice made in it ticks at once.
        open?.let { shown -> filters.firstOrNull { it.title == shown.title }?.let { current -> FilterSheet(current, onDismiss = { open = null }) } }
    }
}

/** A filter as a toggle button: round when "all", a squarer shape and a filled color when a choice is active. It morphs between them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilterToggle(spec: FilterSpec, onOpen: () -> Unit) {
    ToggleButton(
        checked = spec.selected != null,
        onCheckedChange = { onOpen() },
        shapes = ToggleButtonDefaults.shapes(),
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        Text(spec.selectedLabel ?: spec.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.padding(start = 2.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ResetButton(onReset: () -> Unit) {
    ExTextButton(onClick = onReset) {
        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("Reset", modifier = Modifier.padding(start = 6.dp))
    }
}

/** The search field, a pill like Material's search bar: applies as you type, and by the keyboard's search key. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchField(text: String, onText: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus: FocusManager = LocalFocusManager.current
    SearchBar(
        inputField = {
            SearchBarDefaults.InputField(
                query = text,
                onQueryChange = onText,
                onSearch = { focus.clearFocus() },
                expanded = false,
                onExpandedChange = {},
                placeholder = { Text("Search events") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") } },
            )
        },
        expanded = false,
        onExpandedChange = {},
        modifier = modifier,
        shape = CircleShape,
        colors = SearchBarDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = {},
    )
}

/** A phone's filter: a bottom sheet with big rounded choices as one connected list, the chosen one in the primary color. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilterSheet(spec: FilterSpec, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(spec.title, style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = 12.dp))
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
        Row(Modifier.defaultMinSize(minHeight = 60.dp).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
