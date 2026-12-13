package me.sandstorm.ruthless.admin.policy

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExGroup
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExTile
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.controlColor
import me.sandstorm.ruthless.admin.ui.UsageNote
import androidx.compose.runtime.CompositionLocalProvider
import me.sandstorm.ruthless.admin.ui.LocalReturnHere
import me.sandstorm.ruthless.admin.ui.Reopen
import me.sandstorm.ruthless.admin.ui.fadingEdges

// The timers dialog of the panel (app-timers-dialog.tsx): a daily limit and time windows for one app, for the New apps template,
// or (bulk) a template written over every app shown. A bottom sheet here. Edits go straight into the policy draft; the Save bar
// writes them.

private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** Bulk mode: the dialog edits a template that [onApply] writes over the timers of [count] apps (those shown in the list). */
data class BulkTimers(val count: Int, val onApply: () -> Unit)

/** The frame of the timers sheets: a title, a scrolling body and the buttons. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TimersFrame(title: String, onClose: () -> Unit, bulk: BulkTimers?, content: @Composable () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Slide away first, then do what the button was for.
    fun leave(then: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { then() }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Text(title, style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        val scroll = rememberScrollState()
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().fadingEdges(scroll).verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bulk != null) {
                ExTextButton(onClick = { leave(onClose) }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Cancel", style = MaterialTheme.typography.titleMediumEmphasized) }
                ExButton(onClick = { leave(bulk.onApply) }, enabled = bulk.count > 0, modifier = Modifier.weight(1f)) {
                    Text("Apply to ${bulk.count} ${if (bulk.count == 1) "app" else "apps"}", style = MaterialTheme.typography.titleMediumEmphasized)
                }
            } else {
                ExButton(onClick = { leave(onClose) }, modifier = Modifier.fillMaxWidth()) { Text("Done", style = MaterialTheme.typography.titleMediumEmphasized) }
            }
        }
    }
}

/** A weekday as a round toggle that squares off when it is not picked. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DayToggle(name: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val corner by animateDpAsState(if (selected) 24.dp else 10.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "day-corner")
    val scheme = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, enabled = enabled, modifier = modifier,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (selected) scheme.primary else controlColor(),
        contentColor = if (!enabled) scheme.onSurface.copy(alpha = 0.38f) else if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
    ) {
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(name, style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
}

/** One time window: when it applies, and whether the app only works inside it or is blocked inside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowEditor(window: TimeWindow, enabled: Boolean, onChange: (TimeWindow) -> Unit, onRemove: () -> Unit) {
    ExGroup {
        ExTile(Tone.Tertiary) {
            Choice(
                listOf(ChoiceOption(WindowMode.Allow, "Only during", enabled, LevelTone.Allow), ChoiceOption(WindowMode.Block, "Blocked during", enabled, LevelTone.Block)),
                window.mode, { onChange(window.copy(mode = it)) }, description = "Window type",
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DAY_NAMES.forEachIndexed { i, name ->
                    val day = i + 1
                    DayToggle(
                        name, day in window.days, enabled,
                        { onChange(window.copy(days = if (day in window.days) window.days - day else (window.days + day).sorted())) },
                        Modifier.weight(1f),
                    )
                }
            }
        }
        ExTile(Tone.Tertiary) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                TimeField("From", window.from, { onChange(window.copy(from = it)) }, enabled = enabled)
                Text("to", style = MaterialTheme.typography.titleMedium)
                TimeField("To", window.to, { onChange(window.copy(to = it)) }, enabled = enabled)
            }
            if (window.days.isEmpty()) Text("Pick at least one day, or this window never applies.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (window.from == window.to) Text("The same start and end means the whole day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (window.to < window.from) Text("Ends after midnight, on the next day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ExTextButton(onClick = onRemove, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Remove")
                }
            }
        }
    }
}

private fun newWindow(app: String) = TimeWindow(newWindowId(app), WindowMode.Allow, listOf(1, 2, 3, 4, 5), "15:00", "18:00")

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WindowsHeading(note: String? = null) {
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Time windows", style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AddWindowButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    ExTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun BulkNote(count: Int) = Text(
    "This replaces the timers of the $count ${if (count == 1) "app" else "apps"} shown in the list. With no limit and no windows set here, it clears them.",
    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp),
)

/** The timers of one app, or the template for new apps, in the shared policy (or a template: no User choices). */
@Composable
fun SharedTimersDialog(app: String, label: String, value: AppTimers, onChange: (AppTimers) -> Unit, onClose: () -> Unit, enabled: Boolean = true, bulk: BulkTimers? = null, why: String? = null, noUsage: List<String> = emptyList(), header: (@Composable () -> Unit)? = null) {
    // A jump from in here comes back to these timers.
    CompositionLocalProvider(LocalReturnHere provides Reopen("timers", if (app == "new" || app == "bulk") label else "$label timers", mapOf("app" to app))) {
    TimersFrame(label, onClose, bulk) {
        if (bulk != null) BulkNote(bulk.count)
        header?.invoke()
        if (!enabled && why != null) SettingNote(why)
        ExGroup {
            ExTile(Tone.Primary) {
                SwitchRow(
                    "Daily limit", "Total time in the app per day, shared across the User's devices. The app is suspended when it runs out, and counting starts again at the daily reset.",
                    value.limit != null, { on -> onChange(value.copy(limit = if (on) 30 else null)) }, enabled = enabled, icon = Icons.Filled.Timer,
                )
                UsageNote(noUsage, before = onClose)
            }
            if (value.limit != null) {
                ExTile(Tone.Primary) {
                    ValueSetting("Minutes per day", "0 blocks the app all day.") {
                        NumberField("Minutes", value.limit, { onChange(value.copy(limit = it)) }, 0, 1440, enabled = enabled, suffix = "min")
                    }
                }
            }
        }
        WindowsHeading("With a window of “only during”, the app works just inside it. With “blocked during”, it is suspended inside it. Blocked wins when both apply.")
        for (w in value.windows) {
            WindowEditor(w, enabled, { nw -> onChange(value.copy(windows = value.windows.map { if (it.id == w.id) nw else it })) }, { onChange(value.copy(windows = value.windows.filter { it.id != w.id })) })
        }
        AddWindowButton("Add a window", enabled) { onChange(value.copy(windows = value.windows + newWindow(app))) }
    }
    }
}

/** The timers of one app for a User: the daily limit follows, switches off or replaces the shared one, shared windows can be switched off, and they can add their own. */
@Composable
fun UserTimersDialog(app: String, label: String, value: UserAppTimers, shared: AppTimers, onChange: (UserAppTimers) -> Unit, onClose: () -> Unit, enabled: Boolean = true, bulk: BulkTimers? = null, why: String? = null, noUsage: List<String> = emptyList()) {
    // A jump from in here comes back to these timers.
    CompositionLocalProvider(LocalReturnHere provides Reopen("timers", if (app == "new" || app == "bulk") label else "$label timers", mapOf("app" to app))) {
    TimersFrame(label, onClose, bulk) {
        if (bulk != null) BulkNote(bulk.count)
        if (!enabled && why != null) SettingNote(why)
        val sharedLimit = shared.limit
        val kind = when (value.limit) { UserLimit.Default -> 0; UserLimit.None -> 1; is UserLimit.Set -> 2 }
        ExGroup {
            ExTile(Tone.Primary) {
                ChoiceSetting(
                    "Daily limit", "Total time in the app per day. Default follows the shared policy.",
                    listOf(
                        ChoiceOption(0, if (bulk != null) "Default" else "Default ${sharedLimit?.let { "$it min" } ?: "none"}", enabled),
                        ChoiceOption(1, "No limit", enabled && (sharedLimit != null || bulk != null)),
                        ChoiceOption(2, "Custom", enabled),
                    ),
                    kind,
                    { k -> onChange(value.copy(limit = when (k) { 0 -> UserLimit.Default; 1 -> UserLimit.None; else -> UserLimit.Set(sharedLimit ?: 30) })) },
                    icon = Icons.Filled.Timer,
                )
                UsageNote(noUsage, before = onClose)
            }
            val limit = value.limit
            if (limit is UserLimit.Set) {
                ExTile(Tone.Primary) {
                    ValueSetting("Minutes per day", "0 blocks the app all day.") {
                        NumberField("Minutes", limit.minutes, { onChange(value.copy(limit = UserLimit.Set(it))) }, 0, 1440, enabled = enabled, suffix = "min")
                    }
                }
            }
        }
        WindowsHeading()
        if (shared.windows.isNotEmpty()) {
            ExGroup {
                for (w in shared.windows) {
                    ExTile(Tone.Secondary) {
                        SwitchRow(
                            "${describeWindow(w)} (shared)", "From the shared policy. Switch off to ignore it for this User.", w.id !in value.off,
                            { on -> onChange(value.copy(off = if (on) value.off - w.id else value.off + w.id)) }, enabled = enabled,
                        )
                    }
                }
            }
        }
        for (w in value.own) {
            WindowEditor(w, enabled, { nw -> onChange(value.copy(own = value.own.map { if (it.id == w.id) nw else it })) }, { onChange(value.copy(own = value.own.filter { it.id != w.id })) })
        }
        AddWindowButton("Add a window for this User", enabled) { onChange(value.copy(own = value.own + newWindow(app))) }
    }
    }
}
