package me.sandstorm.ruthless.admin.logs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/** One choice of a filter: [value] goes into the query (null is "all"), [label] is what the menu says. */
data class FilterOption(val value: String?, val label: String)

/** One filter of the bar: a User, a device, an event type or a time range. [options] starts with the "all" choice, whose value is null. */
data class FilterSpec(val title: String, val options: List<FilterOption>, val selected: String?, val onSelect: (String?) -> Unit) {
    /** The chosen option's label, or null when it is "all" (or not in the list yet). */
    val selectedLabel: String? get() = if (selected == null) null else options.firstOrNull { it.value == selected }?.label
}

/**
 * The filters of the Logs list. On a phone ([wide] false) a search box over a row of chips; a chip opens a bottom sheet with its
 * choices. On a tablet the four filters are menus side by side with the search box. Choices apply at once.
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
    if (wide) {
        FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in filters) FilterMenu(f, Modifier.width(188.dp))
            SearchField(text, onText, Modifier.width(260.dp))
            if (active) AssistChip(onClick = onReset, label = { Text("Reset") }, leadingIcon = { Icon(Icons.Filled.Close, null) }, modifier = Modifier.padding(top = 12.dp))
        }
    } else {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchField(text, onText, Modifier.fillMaxWidth())
            var open by remember { mutableStateOf<FilterSpec?>(null) }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(0.dp)) {
                items(filters, key = { it.title }) { f ->
                    FilterChip(
                        selected = f.selected != null,
                        onClick = { open = f },
                        label = { Text(f.selectedLabel ?: f.title) },
                        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
                    )
                }
                if (active) item(key = "reset") { AssistChip(onClick = onReset, label = { Text("Reset") }, leadingIcon = { Icon(Icons.Filled.Close, null) }) }
            }
            // The sheet shows the filter as it is now, so a choice made in it ticks at once.
            open?.let { shown -> filters.firstOrNull { it.title == shown.title }?.let { current -> FilterSheet(current, onDismiss = { open = null }) } }
        }
    }
}

/** The search box: applies as you type, and by the keyboard's search key. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchField(text: String, onText: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus: FocusManager = LocalFocusManager.current
    TextField(
        value = text,
        onValueChange = onText,
        modifier = modifier,
        singleLine = true,
        placeholder = { Text("Search events") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") } },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

/** A tablet's filter: an outlined box that opens a menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterMenu(spec: FilterSpec, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = spec.selectedLabel ?: spec.options.first().label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(spec.title) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (o in spec.options) {
                DropdownMenuItem(
                    text = { Text(o.label) },
                    onClick = { spec.onSelect(o.value); expanded = false },
                    trailingIcon = { if (o.value == spec.selected) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                )
            }
        }
    }
}

/** A phone's filter: a bottom sheet with the choices, the chosen one ticked. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FilterSheet(spec: FilterSpec, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(spec.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
        LazyColumn {
            items(spec.options, key = { it.value ?: "" }) { o ->
                ListItem(
                    headlineContent = { Text(o.label) },
                    trailingContent = { if (o.value == spec.selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable { spec.onSelect(o.value); onDismiss() },
                )
            }
        }
    }
}
