package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A segmented choice made of connected toggle buttons (the Expressive replacement for `SingleChoiceSegmentedButtonRow`):
 * [options] share the width, the [selected] one is filled, and the ends are rounder than the joints.
 * Written for Home's dialogs; it could be promoted into the kit.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = i == selected, onCheckedChange = { onSelect(i) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shapes = shapes,
            ) { Text(label, maxLines = 1) }
        }
    }
}
