package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// The timers dialog of the panel (app-timers-dialog.tsx): a daily limit and time windows for one app, for the New apps template,
// or (bulk) a template written over every app shown. Edits go straight into the policy draft; the Save bar writes them.

private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** Bulk mode: the dialog edits a template that [onApply] writes over the timers of [count] apps (those shown in the list). */
data class BulkTimers(val count: Int, val onApply: () -> Unit)

/** The frame of the timers dialogs: a title, a scrolling body and the buttons. */
@Composable
private fun TimersFrame(title: String, onClose: () -> Unit, bulk: BulkTimers?, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth(0.94f).widthIn(max = 560.dp).heightIn(max = 720.dp),
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 3.dp,
        ) {
            Column(Modifier.padding(top = 20.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (bulk != null) {
                        TextButton(onClick = onClose) { Text("Cancel") }
                        Button(onClick = bulk.onApply, enabled = bulk.count > 0) { Text("Apply to ${bulk.count} ${if (bulk.count == 1) "app" else "apps"}") }
                    } else {
                        Button(onClick = onClose) { Text("Done") }
                    }
                }
            }
        }
    }
}

/** One time window: when it applies, and whether the app only works inside it or is blocked inside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowEditor(app: String, window: TimeWindow, enabled: Boolean, onChange: (TimeWindow) -> Unit, onRemove: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(
                listOf(ChoiceOption(WindowMode.Allow, "Only during", enabled), ChoiceOption(WindowMode.Block, "Blocked during", enabled)),
                window.mode, { onChange(window.copy(mode = it)) }, description = "Window type",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                DAY_NAMES.forEachIndexed { i, name ->
                    val day = i + 1
                    FilterChip(
                        selected = day in window.days, enabled = enabled, label = { Text(name) },
                        onClick = { onChange(window.copy(days = if (day in window.days) window.days - day else (window.days + day).sorted())) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField("From", window.from, { onChange(window.copy(from = it)) }, enabled = enabled)
                Text("to", style = MaterialTheme.typography.bodyMedium)
                TimeField("To", window.to, { onChange(window.copy(to = it)) }, enabled = enabled)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { TextButton(onClick = onRemove, enabled = enabled) { Text("Remove") } }
            }
            if (window.days.isEmpty()) Text("Pick at least one day, or this window never applies.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (window.from == window.to) Text("The same start and end means the whole day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (window.to < window.from) Text("Ends after midnight, on the next day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun newWindow(app: String) = TimeWindow(newWindowId(app), WindowMode.Allow, listOf(1, 2, 3, 4, 5), "15:00", "18:00")

@Composable
private fun WindowsHeading(note: String? = null) {
    Text("Time windows", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The timers of one app, or the template for new apps, in the shared policy (or a template: no User choices). */
@Composable
fun SharedTimersDialog(app: String, label: String, value: AppTimers, onChange: (AppTimers) -> Unit, onClose: () -> Unit, enabled: Boolean = true, bulk: BulkTimers? = null, header: (@Composable () -> Unit)? = null) {
    TimersFrame(label, onClose, bulk) {
        if (bulk != null) Text("This replaces the timers of the ${bulk.count} ${if (bulk.count == 1) "app" else "apps"} shown in the list. With no limit and no windows set here, it clears them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        header?.invoke()
        val limited = value.limit != null
        SwitchRow("Daily limit", "Total time in the app per day, shared across the User's devices. The app is suspended when it runs out, and counting starts again at the daily reset.", limited, { on -> onChange(value.copy(limit = if (on) 30 else null)) }, enabled = enabled)
        if (value.limit != null) {
            ValueSetting("Minutes per day", "0 blocks the app all day.") {
                NumberField("Minutes", value.limit, { onChange(value.copy(limit = it)) }, 0, 1440, enabled = enabled, suffix = "min")
            }
        }
        WindowsHeading("With a window of “only during”, the app works just inside it. With “blocked during”, it is suspended inside it. Blocked wins when both apply.")
        for (w in value.windows) {
            WindowEditor(app, w, enabled, { nw -> onChange(value.copy(windows = value.windows.map { if (it.id == w.id) nw else it })) }, { onChange(value.copy(windows = value.windows.filter { it.id != w.id })) })
        }
        OutlinedButton(onClick = { onChange(value.copy(windows = value.windows + newWindow(app))) }, enabled = enabled) { Text("Add a window") }
    }
}

/** The timers of one app for a User: the daily limit follows, switches off or replaces the shared one, shared windows can be switched off, and they can add their own. */
@Composable
fun UserTimersDialog(app: String, label: String, value: UserAppTimers, shared: AppTimers, onChange: (UserAppTimers) -> Unit, onClose: () -> Unit, enabled: Boolean = true, bulk: BulkTimers? = null) {
    TimersFrame(label, onClose, bulk) {
        if (bulk != null) Text("This replaces the timers of the ${bulk.count} ${if (bulk.count == 1) "app" else "apps"} shown in the list. With no limit and no windows set here, it clears them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val sharedLimit = shared.limit
        val kind = when (value.limit) { UserLimit.Default -> 0; UserLimit.None -> 1; is UserLimit.Set -> 2 }
        ChoiceSetting(
            "Daily limit", "Total time in the app per day. Default follows the shared policy.",
            listOf(
                ChoiceOption(0, if (bulk != null) "Default" else "Default ${sharedLimit?.let { "$it min" } ?: "none"}", enabled),
                ChoiceOption(1, "No limit", enabled && (sharedLimit != null || bulk != null)),
                ChoiceOption(2, "Custom", enabled),
            ),
            kind,
            { k -> onChange(value.copy(limit = when (k) { 0 -> UserLimit.Default; 1 -> UserLimit.None; else -> UserLimit.Set(sharedLimit ?: 30) })) },
        )
        val limit = value.limit
        if (limit is UserLimit.Set) {
            ValueSetting("Minutes per day", "0 blocks the app all day.") {
                NumberField("Minutes", limit.minutes, { onChange(value.copy(limit = UserLimit.Set(it))) }, 0, 1440, enabled = enabled, suffix = "min")
            }
        }
        WindowsHeading()
        for (w in shared.windows) {
            SwitchRow(
                "${describeWindow(w)} (shared)", "From the shared policy. Switch off to ignore it for this User.", w.id !in value.off,
                { on -> onChange(value.copy(off = if (on) value.off - w.id else value.off + w.id)) }, enabled = enabled,
            )
        }
        for (w in value.own) {
            WindowEditor(app, w, enabled, { nw -> onChange(value.copy(own = value.own.map { if (it.id == w.id) nw else it })) }, { onChange(value.copy(own = value.own.filter { it.id != w.id })) })
        }
        OutlinedButton(onClick = { onChange(value.copy(own = value.own + newWindow(app))) }, enabled = enabled) { Text("Add a window for this User") }
    }
}
