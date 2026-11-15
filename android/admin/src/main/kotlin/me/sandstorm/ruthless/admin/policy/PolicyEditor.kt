package me.sandstorm.ruthless.admin.policy

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.ui.EmptyState
import me.sandstorm.ruthless.admin.ui.ErrorState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.SharedPolicy

// The policy editor as list content: one editor for both scopes (the shared Policy page and a User's own policy), as the panel's
// policy-editor.tsx is. The state lives in a PolicyEditorState (see there), so this only draws it.

private val Scope.key: String get() = when (this) { Scope.Shared -> "policy:shared"; is Scope.User -> "policy:user:$id" }

private const val SAVED_MESSAGE = "Saved. Online devices update within a few seconds; offline ones at their next sync."

/** Reads the Server when first shown and each time it says something changed. Put it where it stays composed while the editor shows. */
@Composable
fun PolicyEffects(state: PolicyEditorState) {
    val app = LocalAdmin.current
    val context = LocalContext.current
    val session by app.session.state.collectAsState()
    LaunchedEffect(state, session) {
        if (!session.signedIn) return@LaunchedEffect
        state.adopt(session.serverUrl + "\n" + session.token)
        state.showPackages = PolicyPrefs.showPackages(context)
        state.refresh(app.client)
        app.events.changes.collect { state.refresh(app.client) }
    }
}

/** The one display preference of the editor that is kept (the panel keeps it in a cookie). */
object PolicyPrefs {
    private const val KEY = "show_packages"
    private fun prefs(context: Context) = context.getSharedPreferences("admin_ui", Context.MODE_PRIVATE)
    fun showPackages(context: Context) = prefs(context).getBoolean(KEY, false)
    fun setShowPackages(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY, on).apply()
}

// ---- the Save bar ------------------------------------------------------------------------------------------------------

/** The unsaved-changes bar: Discard and Save, shown while the draft differs from what is saved, while saving, and after a failed save. */
@Composable
fun PolicySaveBar(state: PolicyEditorState, modifier: Modifier = Modifier) {
    val app = LocalAdmin.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val visible = state.dirty || state.status == SaveStatus.Saving || state.status == SaveStatus.Error
    AnimatedVisibility(visible, modifier, enter = expandVertically(), exit = shrinkVertically()) {
        val saving = state.status == SaveStatus.Saving
        Surface(Modifier.fillMaxWidth().padding(12.dp).semantics { contentDescription = "Unsaved changes" }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 6.dp) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f)) {
                    when (state.status) {
                        SaveStatus.Error -> {
                            Text("Could not save.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.inversePrimary)
                            state.saveError?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        }
                        SaveStatus.Saving -> Text("Saving…", style = MaterialTheme.typography.bodyMedium)
                        else -> Text("Unsaved changes", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                TextButton(onClick = { state.discard() }, enabled = !saving) { Text("Discard", color = MaterialTheme.colorScheme.inversePrimary) }
                Button(
                    onClick = {
                        scope.launch {
                            when (val r = state.save(app.client) { id -> state.saved?.apps?.firstOrNull { it.id == id }?.label ?: id }) {
                                SaveOutcome.Saved -> {
                                    snackbar.showSnackbar(SAVED_MESSAGE)
                                    state.refresh(app.client)
                                }
                                is SaveOutcome.Refused -> snackbar.showSnackbar(r.message)
                                is SaveOutcome.Failed -> Unit
                            }
                        }
                    },
                    enabled = !saving,
                ) { Text("Save") }
            }
        }
    }
}

// ---- the list ----------------------------------------------------------------------------------------------------------

@Composable
private fun EditorLoading(state: PolicyEditorState) {
    val app = LocalAdmin.current
    val scope = rememberCoroutineScope()
    val error = state.loadError
    if (error != null) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Could not load", style = MaterialTheme.typography.titleLarge)
            Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            OutlinedButton(onClick = { scope.launch { state.refresh(app.client) } }) { Text("Try again") }
        }
    } else {
        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { @OptIn(ExperimentalMaterial3ExpressiveApi::class) LoadingIndicator() }
    }
}

/** The editor's items. Call it from a LazyColumn's content; [PolicyEffects] and [PolicySaveBar] go with it. */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.policyEditorItems(state: PolicyEditorState) {
    val key = state.scope.key
    val s = state.saved
    val d = state.draft
    val docs = state.current
    if (s == null || d == null || docs == null) {
        item(key = "$key:loading") { EditorLoading(state) }
        return
    }
    val loaded = state.loaded!!
    val isShared = s.isShared
    val sharedNow = s.sharedNow
    val rows = appRows(s, d, state.showSystem, state.query)
    val levelOf = { id: String -> docs.levelOf(id) }
    val visible = rows.filter { showMatches(state.show, levelOf(it.id)) }
    val allowedCount = rows.count { levelOf(it.id) != SharedLevel.Blocked }
    val effectiveTimers = timersFromRules(docs.effective.rules)
    val alwaysDisabled = !s.supports("always_on_apps")
    val timersDisabled = !s.supports("rules_engine")

    item(key = "$key:settings") {
        val app = LocalAdmin.current
        val scope = rememberCoroutineScope()
        SettingsCard(state, s, d, loaded.userName, loaded.docking) { scope.launch { state.refresh(app.client) } }
    }
    item(key = "$key:filters") { FilterBlock(state, s) }
    item(key = "$key:always") {
        Text(
            "Always means allowed, and the app keeps working when a daily limit or a schedule would block it, or a docking penalty applies. A blocked app stays blocked.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (s.apps.isEmpty()) {
        item(key = "$key:none") { EmptyState("No apps yet", "They appear here after a paired device syncs.") }
        return
    }
    item(key = "$key:summary") {
        Text("${visible.size} ${if (visible.size == 1) "app" else "apps"} shown · $allowedCount of ${rows.size} allowed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    item(key = "$key:new-apps") { NewAppsRow(state, s, d, docs, alwaysDisabled, timersDisabled) }
    if (visible.isNotEmpty()) item(key = "$key:bulk") { BulkRow(state, s, d, visible, alwaysDisabled, timersDisabled) }
    items(visible.size, key = { "$key:app:${visible[it].id}" }) { i ->
        val row = visible[i]
        AppRowCard(state, s, d, row, sharedNow, effectiveTimers[row.id], alwaysDisabled)
    }
    if (visible.isEmpty()) item(key = "$key:nomatch") { EmptyState("No apps match", "Clear the search or switch the filter back to All.") }
}

/** Search, the Show filter and the two view switches. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBlock(state: PolicyEditorState, s: SavedPolicy) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.query, onValueChange = { state.query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = { if (state.query.isNotEmpty()) IconButton(onClick = { state.query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in Show.entries) FilterChip(selected = state.show == option, onClick = { state.show = option }, label = { Text(option.label) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val systemOk = s.supports("show_system_apps")
            LabelledSwitch("System apps", state.showSystem, systemOk) { state.showSystem = it }
            LabelledSwitch("Package names", state.showPackages, true) {
                state.showPackages = it
                PolicyPrefs.setShowPackages(context, it)
            }
        }
    }
}

@Composable
private fun LabelledSwitch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.selectable(selected = checked, enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) }).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- rows --------------------------------------------------------------------------------------------------------------

@Composable
private fun RowCard(container: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun TimersButton(summary: String, description: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Icon(Icons.Filled.Timer, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowHeader(icon: @Composable () -> Unit, title: String, small: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!small.isNullOrEmpty()) Text(small, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun sharedAccessLabel(a: NewApps.Access?) = when (a) { NewApps.Access.ALLOWED -> "Allow"; NewApps.Access.ALWAYS -> "Always"; else -> "Block" }

/** What an app gets when it first turns up: the access, and a timers template. A setting, not a filter: search and the filter never hide it. */
@Composable
private fun NewAppsRow(state: PolicyEditorState, s: SavedPolicy, d: Draft, docs: Docs, alwaysDisabled: Boolean, timersDisabled: Boolean) {
    val supported = s.supports("new_apps")
    val sharedNow = s.sharedNow
    val sharedTemplate = remember(sharedNow.newApps.timer) { timersFromNew(sharedNow.newApps.timer) }
    val effectiveTemplate = remember(docs.effective.newApps.timer) { timersFromNew(docs.effective.newApps.timer) }
    RowCard(MaterialTheme.colorScheme.surfaceContainerHigh) {
        RowHeader(
            { ShapedIcon(Icons.Filled.Add) }, "New apps",
            "What an app gets when it first turns up. System apps with no icon start as Always.",
        )
        if (s.isShared) {
            Choice(
                listOf(ChoiceOption(NewApps.Access.BLOCKED, "Block", supported), ChoiceOption(NewApps.Access.ALLOWED, "Allow", supported), ChoiceOption(NewApps.Access.ALWAYS, "Always", supported && !alwaysDisabled)),
                d.newAccess, { a -> state.edit { it.copy(newAccess = a) } }, description = "Access for new apps",
            )
        } else {
            Choice(
                listOf(
                    ChoiceOption(UserNewLevel.Default, "Default ${sharedAccessLabel(sharedNow.newApps.access)}", supported),
                    ChoiceOption(UserNewLevel.Allow, "Allow", supported), ChoiceOption(UserNewLevel.Block, "Block", supported), ChoiceOption(UserNewLevel.Always, "Always", supported && !alwaysDisabled),
                ),
                d.userNewLevel, { l -> state.edit { it.copy(userNewLevel = l) } }, description = "Access for new apps for this User",
            )
        }
        TimersButton(describeTimers(effectiveTemplate), "Timers for new apps") { state.newTimersOpen = true }
    }
    if (state.newTimersOpen) {
        if (s.isShared) {
            SharedTimersDialog("new", "Timers for new apps", d.newTimers, { v -> state.edit { it.copy(newTimers = v) } }, { state.newTimersOpen = false }, enabled = !timersDisabled)
        } else {
            val custom = d.userNewTimers != null
            SharedTimersDialog(
                "new", "Timers for new apps", d.userNewTimers ?: sharedTemplate, { v -> state.edit { it.copy(userNewTimers = v) } }, { state.newTimersOpen = false },
                enabled = !timersDisabled && custom,
                header = {
                    ChoiceSetting(
                        "Limits for new apps", "Custom replaces the shared limit and windows as a whole.",
                        listOf(ChoiceOption(false, "Default", !timersDisabled), ChoiceOption(true, "Custom", !timersDisabled)),
                        custom, { c -> state.edit { it.copy(userNewTimers = if (c) timersFromNew(sharedNow.newApps.timer) else null) } },
                    )
                },
            )
        }
    }
}

/** The first row of the list: access and timers for every app shown at once (search and the filter decide which). */
@Composable
private fun BulkRow(state: PolicyEditorState, s: SavedPolicy, d: Draft, visible: List<AppRow>, alwaysDisabled: Boolean, timersDisabled: Boolean) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val ids = visible.map { it.id }
    RowCard(MaterialTheme.colorScheme.surfaceContainerHigh) {
        RowHeader(
            { ShapedIcon(Icons.Filled.Settings) }, "All shown apps",
            "${visible.size} ${if (visible.size == 1) "app" else "apps"}. Search and the filter narrow it.",
        )
        if (s.isShared) {
            Choice(
                listOf(ChoiceOption(SharedLevel.Blocked, "Block"), ChoiceOption(SharedLevel.Allowed, "Allow"), ChoiceOption(SharedLevel.Always, "Always", !alwaysDisabled)),
                commonLevel(visible.map { sharedLevelOf(d.mode, d.listed, d.sharedAlwaysOn, it.id) }), { l -> state.edit { it.setShared(ids, l) } }, description = "Access for all shown apps",
            )
        } else {
            Choice(
                listOf(ChoiceOption(UserLevel.Default, "Default"), ChoiceOption(UserLevel.Allow, "Allow"), ChoiceOption(UserLevel.Block, "Block"), ChoiceOption(UserLevel.Always, "Always", !alwaysDisabled)),
                commonLevel(visible.map { d.levels[it.id] ?: UserLevel.Default }), { l -> state.edit { it.setUser(ids, l) } }, description = "Access for all shown apps",
            )
        }
        OutlinedButton(
            onClick = { state.bulkShared = AppTimers(); state.bulkUser = UserAppTimers(); state.bulkOpen = true },
            enabled = !timersDisabled, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Set timers for all shown apps" },
        ) { Text("Set timers") }
    }
    if (state.bulkOpen) {
        val bulk = BulkTimers(ids.size) {
            if (s.isShared) state.edit { it.bulkTimers(ids, state.bulkShared) } else state.edit { it.bulkUserTimers(ids, state.bulkUser) }
            state.bulkOpen = false
            scope.launch { snackbar.showSnackbar("Timers set for ${ids.size} ${if (ids.size == 1) "app" else "apps"}. Save to keep them.") }
        }
        if (s.isShared) {
            SharedTimersDialog("bulk", "Timers for all shown apps", state.bulkShared, { state.bulkShared = it }, { state.bulkOpen = false }, enabled = !timersDisabled, bulk = bulk)
        } else {
            UserTimersDialog("bulk", "Timers for all shown apps", state.bulkUser, AppTimers(), { state.bulkUser = it }, { state.bulkOpen = false }, enabled = !timersDisabled, bulk = bulk)
        }
    }
}

/** One app: its access, and its timers in a dialog. */
@Composable
private fun AppRowCard(state: PolicyEditorState, s: SavedPolicy, d: Draft, row: AppRow, sharedNow: me.sandstorm.ruthless.core.policy.EffectivePolicy, timers: AppTimers?, alwaysDisabled: Boolean) {
    val timersDisabled = !s.supports("rules_engine")
    val small = buildString {
        if (state.showPackages || row.label == row.id) append(row.id)
        if (row.unknown) append(" (not reported by any device)")
        if (!row.launchable) append(if (isEmpty()) "system" else " system")
    }
    RowCard(MaterialTheme.colorScheme.surfaceContainer) {
        RowHeader({ AppIcon(row.title) }, row.title, small)
        if (s.isShared) {
            Choice(
                listOf(ChoiceOption(SharedLevel.Blocked, "Block"), ChoiceOption(SharedLevel.Allowed, "Allow"), ChoiceOption(SharedLevel.Always, "Always", !alwaysDisabled)),
                sharedLevelOf(d.mode, d.listed, d.sharedAlwaysOn, row.id), { l -> state.edit { it.setShared(listOf(row.id), l) } }, description = "Access: ${row.label}",
            )
        } else {
            val defaultLabel = when {
                me.sandstorm.ruthless.core.policy.appAccess(sharedNow, row.id) == me.sandstorm.ruthless.core.policy.AppAccess.BLOCKED -> "Default Block"
                row.id in sharedNow.alwaysOnApps -> "Default Always"
                else -> "Default Allow"
            }
            Choice(
                listOf(ChoiceOption(UserLevel.Default, defaultLabel), ChoiceOption(UserLevel.Allow, "Allow"), ChoiceOption(UserLevel.Block, "Block"), ChoiceOption(UserLevel.Always, "Always", !alwaysDisabled)),
                d.levels[row.id] ?: UserLevel.Default, { l -> state.edit { it.setUser(listOf(row.id), l) } }, description = "Access for this User: ${row.label}",
            )
        }
        TimersButton(describeTimers(timers), "Timers for ${row.label}") { state.timersApp = row.id }
    }
    if (state.timersApp == row.id) {
        val close = { state.timersApp = null }
        val current = state.draft ?: d
        if (s.isShared) {
            SharedTimersDialog(row.id, row.title, current.timers[row.id] ?: AppTimers(), { v -> state.edit { it.copy(timers = it.timers + (row.id to v)) } }, close, enabled = !timersDisabled)
        } else {
            UserTimersDialog(
                row.id, row.title, current.userTimers[row.id] ?: UserAppTimers(), timersFromRules(s.shared.rules ?: emptyList())[row.id] ?: AppTimers(),
                { v -> state.edit { it.copy(userTimers = it.userTimers + (row.id to v)) } }, close, enabled = !timersDisabled,
            )
        }
    }
}

// ---- docking, per device -------------------------------------------------------------------------------------------------

private val CHECK_RESULT = mapOf("docked" to "Docked in time", "missed" to "Not docked in time", "not_checked" to "Not checked")

private fun formatTime(context: Context, ts: Long) = DateUtils.formatDateTime(context, ts, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)

/**
 * Where each of a User's devices stands with the docking rule, shown under the rule while it is on: the usual device tile, a line for
 * docked now and how the last deadline went, a Default / Exempt choice (it saves at once: it belongs to the device, not to the draft)
 * and the penalties in force, with a way to take them back.
 */
@Composable
internal fun DockingDevices(s: SavedPolicy, docking: DockingInfo?, onRefresh: () -> Unit) {
    val app = LocalAdmin.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    if ("docking" !in s.features) Text("No device of this User reports the docking capability yet. Update its Guard.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val devices = docking?.devices ?: emptyList()
    if (devices.isEmpty()) Text("No devices yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (device in devices) {
        val status = docking?.statuses?.get(device.id)
        val last = status?.checks?.firstOrNull()
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DeviceRow(device, onChanged = onRefresh)
            Text(
                buildString {
                    append(if (status?.dockedSince != null) "Docked since ${formatTime(context, status.dockedSince)}" else "Not docked")
                    if (last != null) append(" · Last deadline: ${CHECK_RESULT[last.result] ?: last.result} (${formatTime(context, last.deadlineAt)})")
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ChoiceSetting(
                "Docking", null,
                listOf(ChoiceOption(true, "Default"), ChoiceOption(false, "Exempt")),
                device.dockingEnabled,
                { enabled ->
                    scope.launch {
                        try {
                            app.client.put("/api/admin/devices/${device.id}/docking", buildJsonObject { put("enabled", enabled) })
                            snackbar.showSnackbar(if (enabled) "The docking rule applies to ${device.name}." else "${device.name} is exempt from the docking rule.")
                            onRefresh()
                        } catch (e: IOException) {
                            snackbar.showSnackbar("Could not save. ${e.readable()}")
                        }
                    }
                },
            )
            for (p in status?.penalties ?: emptyList()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${if (p.type == me.sandstorm.ruthless.core.model.Penalty.Type.RESTRICTED_DAY) "Restricted day" else "${p.minutes} min off every limit"} for ${device.name}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text("Applies on the day that starts ${p.day}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            try {
                                app.client.delete("/api/admin/penalties/${p.id}")
                                snackbar.showSnackbar("Penalty for ${device.name} taken back.")
                                onRefresh()
                            } catch (e: IOException) {
                                snackbar.showSnackbar("Could not take the penalty back. ${e.readable()}")
                            }
                        }
                    }) { Text("Take back") }
                }
            }
        }
    }
}
