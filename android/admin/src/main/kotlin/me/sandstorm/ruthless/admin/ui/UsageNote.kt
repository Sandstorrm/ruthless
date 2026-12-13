package me.sandstorm.ruthless.admin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Counting time in apps needs usage access, which only a Dock can give: daily limits and Usage depend on it, as the
 * panel says (`UsageNote`). [missing] names the devices that lack it, which turns the line into a warning.
 */
@Composable
fun UsageNote(missing: List<String>, modifier: Modifier = Modifier, before: () -> Unit = {}) {
    val text = if (missing.isEmpty()) "Counting needs each device to have been plugged into a Dock once."
    else "Not counted on ${missing.joinToString()}, so daily limits do not work there. Plug ${if (missing.size == 1) "it" else "them"} into a Dock once."
    DockText(text, MaterialTheme.typography.bodySmall, if (missing.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error, modifier, before)
}
