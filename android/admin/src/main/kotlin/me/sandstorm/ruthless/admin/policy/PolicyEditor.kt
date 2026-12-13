package me.sandstorm.ruthless.admin.policy

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.ui.AnimatedCount
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExCountFilter
import me.sandstorm.ruthless.admin.ui.ExFloatingBar
import me.sandstorm.ruthless.admin.ui.ExGroup
import me.sandstorm.ruthless.admin.ui.ExSoftTextField
import me.sandstorm.ruthless.admin.ui.ExSwitch
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExTile
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.SectionTitle
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.StatusColors
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.denyColors
import me.sandstorm.ruthless.admin.ui.okColors
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.springInOnce
import me.sandstorm.ruthless.admin.ui.toneAt
import me.sandstorm.ruthless.core.model.NewApps
import java.text.DateFormat
import java.util.Date
import me.sandstorm.ruthless.admin.ui.OnReopen

// The policy editor as list content: one editor for both scopes (the shared Policy page and a User's own policy), as the panel's
// policy-editor.tsx is. The state lives in a PolicyEditorState (see there), so this only draws it.

private val Scope.key: String get() = when (this) { Scope.Shared -> "policy:shared"; is Scope.User -> "policy:user:$id" }

private const val SAVED_MESSAGE = "Saved. Online devices update within a few seconds; offline ones at their next sync."

private const val ALWAYS_NOTE = "Always means allowed, and the app keeps working when a daily limit or a schedule would block it, or a docking penalty applies. A blocked app stays blocked."

/** Reads the Server when first shown and each time it says something changed. Put it where it stays composed while the editor shows. */
@Composable
fun PolicyEffects(state: PolicyEditorState) {
    // Return, after a jump out of a timers popup: open the same one again.
    OnReopen("timers") { was ->
        when (val which = was["app"]) {
            "new" -> state.newTimersOpen = true
            "bulk" -> state.bulkOpen = true
            else -> state.timersApp = which
        }
    }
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

/**
 * The unsaved-changes bar: how many changes, Discard and Save, shown while the draft differs from what is saved, while
 * saving, and after a failed save. A floating pill that springs in; [fromTop] when it sticks to the top of a list.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PolicySaveBar(state: PolicyEditorState, modifier: Modifier = Modifier, fromTop: Boolean = false) {
    val app = LocalAdmin.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val visible = state.dirty || state.status == SaveStatus.Saving || state.status == SaveStatus.Error
    val saved = state.saved
    val draft = state.draft
    val start = remember(saved) { saved?.let { initialDraft(it) } }
    val count = if (draft != null && start != null) countChanges(draft, start).coerceAtLeast(1) else 1
    // While the bar slides away it keeps showing the last count instead of dropping to nothing.
    val shown = remember { intArrayOf(1) }
    if (visible) shown[0] = count
    val failed = state.status == SaveStatus.Error
    val saving = state.status == SaveStatus.Saving
    val scheme = MaterialTheme.colorScheme
    val onBar = if (failed) scheme.onErrorContainer else scheme.onPrimaryContainer
    ExFloatingBar(
        visible, modifier.semantics { contentDescription = "Unsaved changes" }, fromTop,
        container = if (failed) scheme.errorContainer else scheme.primaryContainer, onContainer = onBar,
    ) {
        Box(Modifier.size(52.dp).background(if (failed) scheme.error else scheme.primary, RoundedCornerShape(26.dp)), contentAlignment = Alignment.Center) {
            AnimatedCount(shown[0], style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.Bold), color = if (failed) scheme.onError else scheme.onPrimary)
        }
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            val title = when {
                failed -> "Not saved"
                saving -> "Saving…"
                shown[0] == 1 -> "change"
                else -> "changes"
            }
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed) Text(state.saveError ?: "Could not save.", style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        ExTextButton(onClick = { state.discard() }, enabled = !saving, modifier = Modifier.heightIn(min = 52.dp)) { Text("Discard", color = onBar, style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1) }
        ExButton(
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
        ) { Text("Save", style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
}

// ---- the list ----------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditorLoading(state: PolicyEditorState) {
    val app = LocalAdmin.current
    val scope = rememberCoroutineScope()
    val error = state.loadError
    if (error != null) {
        ExpressiveCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Could not load", style = MaterialTheme.typography.headlineSmallEmphasized)
                Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                ExButton(onClick = { scope.launch { state.refresh(app.client) } }) { Text("Try again") }
            }
        }
    } else {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
    }
}

/** The editor's items. Call it from a LazyColumn's content; [PolicyEffects] and [PolicySaveBar] go with it. */
fun LazyListScope.policyEditorItems(state: PolicyEditorState) {
    policySettingItems(state)
    policyAppItems(state)
}

/** The first half of the editor: the settings (or, until they are loaded, the spinner). */
fun LazyListScope.policySettingItems(state: PolicyEditorState) {
    val key = state.scope.key
    val s = state.saved
    val d = state.draft
    if (s == null || d == null || state.current == null) {
        item(key = "$key:loading") { EditorLoading(state) }
        return
    }
    val loaded = state.loaded!!
    policySettingSections(key, state, s, d, loaded.userName, loaded.docking)
}

/** The second half of the editor: the app list. Nothing until the policy is loaded. */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.policyAppItems(state: PolicyEditorState) {
    val key = state.scope.key
    val s = state.saved
    val d = state.draft
    val docs = state.current
    if (s == null || d == null || docs == null) return
    val sharedNow = s.sharedNow
    val rows = appRows(s, d, state.showSystem, state.query)
    val levelOf = { id: String -> docs.levelOf(id) }
    val visible = appsShown(rows, state.show, levelOf)
    val allowedCount = rows.count { levelOf(it.id) != SharedLevel.Blocked }
    val counts = Show.entries.associateWith { show -> rows.count { showMatches(show, levelOf(it.id)) } }
    val effectiveTimers = timersFromRules(docs.effective.rules)
    val alwaysDisabled = !s.supports("always_on_apps")
    val timersDisabled = !s.supports("rules_engine")

    item(key = "$key:apps-head") { AppsHead(state, s, counts, visible.size, allowedCount, rows.size, Modifier.animateItem()) }
    if (s.apps.isEmpty()) {
        item(key = "$key:none") { EmptyCard(Icons.Filled.Apps, "No apps yet", "They appear here after a paired device syncs.") }
        return
    }
    if (state.show == Show.Recent && rows.none { it.installedAt != null }) {
        item(key = "$key:no-dates") {
            Text("No install dates yet. A device sends them once its Guard app is up to date.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.animateItem().padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
    val greyed = listOfNotNull(
        "the System apps switch".takeIf { !s.supports("show_system_apps") }, "the New apps choices".takeIf { !s.supports("new_apps") },
        "Always".takeIf { alwaysDisabled }, "timers".takeIf { timersDisabled },
    )
    if (greyed.isNotEmpty()) {
        item(key = "$key:greyed") {
            val why = (if (s.isShared) UNSUPPORTED_SHARED else UNSUPPORTED_USER).replaceFirstChar { it.lowercase() }
            Box(Modifier.animateItem().padding(horizontal = 12.dp, vertical = 4.dp)) { SettingNote("${greyed.joinToString(", ").replaceFirstChar { it.uppercase() }}: $why") }
        }
    }
    item(key = "$key:new-apps") { Box(Modifier.animateItem()) { NewAppsRow(state, s, d, docs, alwaysDisabled, timersDisabled) } }
    if (visible.isNotEmpty()) item(key = "$key:bulk") { Box(Modifier.animateItem()) { BulkRow(state, s, d, visible, alwaysDisabled, timersDisabled) } }
    items(visible.size, key = { "$key:app:${visible[it].id}" }) { i ->
        val row = visible[i]
        Box(Modifier.animateItem()) { AppRowCard(state, s, d, row, sharedNow, effectiveTimers[row.id], alwaysDisabled) }
    }
    if (visible.isEmpty()) item(key = "$key:nomatch") { EmptyCard(Icons.Filled.Search, "No apps match", "Clear the search or switch the filter back to All.") }
    item(key = "$key:always") {
        Text(ALWAYS_NOTE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.animateItem().padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

/** Why the timer controls are greyed out, when the devices cannot do timers. */
private fun whyNoTimers(s: SavedPolicy) = if (s.isShared) UNSUPPORTED_SHARED else UNSUPPORTED_USER

/** An empty list's explanation, on a card with a shape-cut icon. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyCard(icon: ImageVector, title: String, text: String) {
    ExpressiveCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShapeBadge(title, Tone.Tertiary, size = 72.dp) { Icon(icon, null, Modifier.size(34.dp), tint = Tone.Tertiary.onContainer()) }
            Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** The list's heading: search, the Show filter, the two view switches and the totals. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppsHead(state: PolicyEditorState, s: SavedPolicy, counts: Map<Show, Int>, shownCount: Int, allowedCount: Int, total: Int, modifier: Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth().springInOnce("${state.scope.key}:apps-head", 5), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Apps")
        ExSoftTextField(
            value = state.query, onValueChange = { state.query = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = "Search apps",
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (state.query.isNotEmpty()) ({ IconButton(onClick = { state.query = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } }) else null,
        )
        // The filter, as big counts: how many apps each choice would show.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (option in Show.entries) {
                val lit = when (option) {
                    Show.All -> StatusColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                    Show.Recent -> StatusColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    Show.Blocked -> denyColors()
                    Show.Allowed -> okColors()
                    Show.Always -> StatusColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                ExCountFilter(
                    state.show == option, { state.show = option }, when (option) { Show.All -> "All"; Show.Recent -> "Recent"; else -> option.label }, counts[option] ?: 0, lit,
                    Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "${option.label}, ${counts[option] ?: 0}" },
                )
            }
        }
        if (s.apps.isNotEmpty()) {
            Text(
                "$shownCount ${if (shownCount == 1) "app" else "apps"} shown · $allowedCount of $total allowed",
                style = MaterialTheme.typography.titleSmallEmphasized, modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        ExGroup {
            val systemOk = s.supports("show_system_apps")
            ViewSwitch(Icons.Filled.Android, "System apps", state.showSystem, systemOk) { state.showSystem = it }
            ViewSwitch(Icons.Filled.Tag, "Package names", state.showPackages, true) {
                state.showPackages = it
                PolicyPrefs.setShowPackages(context, it)
            }
        }
    }
}

@Composable
private fun ViewSwitch(icon: ImageVector, label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ExTile(Tone.Neutral, Modifier.selectable(selected = checked, enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) })) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            ExSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

// ---- rows --------------------------------------------------------------------------------------------------------------

/** The timers of the template rows, as a wide tonal button that says what is set. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TimersButton(summary: String, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    ExTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Icon(Icons.Filled.Timer, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLargeEmphasized, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowHeader(icon: @Composable () -> Unit, title: String, small: String?, summary: String? = null, end: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!small.isNullOrEmpty()) Text(small, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (summary != null) Text(summary, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

/** An app's letter on a shape picked by its package, in a tone picked by its name (the Server only knows names). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppBadge(title: String, id: String) {
    val tone = toneAt(title.hashCode() and 0x7fffffff)
    ShapeBadge(id, tone, size = 48.dp) {
        Text(title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleLargeEmphasized, color = tone.onContainer())
    }
}

private fun sharedAccessLabel(a: NewApps.Access?) = when (a) { NewApps.Access.ALLOWED -> "Allow"; NewApps.Access.ALWAYS -> "Always"; else -> "Block" }

private fun sharedAccessTone(a: NewApps.Access?) = when (a) { NewApps.Access.ALLOWED -> LevelTone.Allow; NewApps.Access.ALWAYS -> LevelTone.Always; else -> LevelTone.Block }

private fun sharedLevels(alwaysDisabled: Boolean) = listOf(
    ChoiceOption(SharedLevel.Blocked, "Block", tone = LevelTone.Block),
    ChoiceOption(SharedLevel.Allowed, "Allow", tone = LevelTone.Allow),
    ChoiceOption(SharedLevel.Always, "Always", !alwaysDisabled, LevelTone.Always),
)

private fun userLevels(default: ChoiceOption<UserLevel>, alwaysDisabled: Boolean) = listOf(
    default,
    ChoiceOption(UserLevel.Allow, "Allow", tone = LevelTone.Allow),
    ChoiceOption(UserLevel.Block, "Block", tone = LevelTone.Block),
    ChoiceOption(UserLevel.Always, "Always", !alwaysDisabled, LevelTone.Always),
)

/** What an app gets when it first turns up: the access, and a timers template. A setting, not a filter: search and the filter never hide it. */
@Composable
private fun NewAppsRow(state: PolicyEditorState, s: SavedPolicy, d: Draft, docs: Docs, alwaysDisabled: Boolean, timersDisabled: Boolean) {
    val supported = s.supports("new_apps")
    val sharedNow = s.sharedNow
    val sharedTemplate = remember(sharedNow.newApps.timer) { timersFromNew(sharedNow.newApps.timer) }
    val effectiveTemplate = remember(docs.effective.newApps.timer) { timersFromNew(docs.effective.newApps.timer) }
    ExGroup {
        ExTile(Tone.Secondary) {
            RowHeader(
                { ShapeBadge("new apps", Tone.Secondary) { Icon(Icons.Filled.Add, null, tint = Tone.Secondary.onContainer()) } }, "New apps",
                "What an app gets when it first turns up. System apps with no icon start as Always.",
            )
            if (s.isShared) {
                Choice(
                    listOf(
                        ChoiceOption(NewApps.Access.BLOCKED, "Block", supported, LevelTone.Block),
                        ChoiceOption(NewApps.Access.ALLOWED, "Allow", supported, LevelTone.Allow),
                        ChoiceOption(NewApps.Access.ALWAYS, "Always", supported && !alwaysDisabled, LevelTone.Always),
                    ),
                    d.newAccess, { a -> state.edit { it.copy(newAccess = a) } }, description = "Access for new apps",
                )
            } else {
                Choice(
                    listOf(
                        ChoiceOption(UserNewLevel.Default, "Default ${sharedAccessLabel(sharedNow.newApps.access)}", supported, sharedAccessTone(sharedNow.newApps.access)),
                        ChoiceOption(UserNewLevel.Allow, "Allow", supported, LevelTone.Allow),
                        ChoiceOption(UserNewLevel.Block, "Block", supported, LevelTone.Block),
                        ChoiceOption(UserNewLevel.Always, "Always", supported && !alwaysDisabled, LevelTone.Always),
                    ),
                    d.userNewLevel, { l -> state.edit { it.copy(userNewLevel = l) } }, description = "Access for new apps for this User",
                )
            }
            TimersButton(describeTimers(effectiveTemplate), "Timers for new apps", { state.newTimersOpen = true })
        }
    }
    if (state.newTimersOpen) {
        if (s.isShared) {
            SharedTimersDialog("new", "Timers for new apps", d.newTimers, { v -> state.edit { it.copy(newTimers = v) } }, { state.newTimersOpen = false }, enabled = !timersDisabled, noUsage = s.noUsage, why = whyNoTimers(s))
        } else {
            val custom = d.userNewTimers != null
            SharedTimersDialog(
                "new", "Timers for new apps", d.userNewTimers ?: sharedTemplate, { v -> state.edit { it.copy(userNewTimers = v) } }, { state.newTimersOpen = false },
                enabled = !timersDisabled && custom,
                noUsage = s.noUsage, why = whyNoTimers(s).takeIf { timersDisabled } ?: "On Default the limits are the shared ones: choose Custom to change them.",
                header = {
                    ExGroup {
                        ExTile(Tone.Secondary) {
                            ChoiceSetting(
                                "Limits for new apps", "Custom replaces the shared limit and windows as a whole.",
                                listOf(ChoiceOption(false, "Default", !timersDisabled), ChoiceOption(true, "Custom", !timersDisabled)),
                                custom, { c -> state.edit { it.copy(userNewTimers = if (c) timersFromNew(sharedNow.newApps.timer) else null) } },
                            )
                        }
                    }
                },
            )
        }
    }
}

/** Access and timers for every app shown at once (search and the filter decide which). */
@Composable
private fun BulkRow(state: PolicyEditorState, s: SavedPolicy, d: Draft, visible: List<AppRow>, alwaysDisabled: Boolean, timersDisabled: Boolean) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val ids = visible.map { it.id }
    ExGroup {
        ExTile(Tone.Primary) {
            RowHeader(
                { ShapeBadge("all shown apps", Tone.Primary) { Icon(Icons.Filled.Apps, null, tint = Tone.Primary.onContainer()) } }, "All shown apps",
                "${visible.size} ${if (visible.size == 1) "app" else "apps"}. Search and the filter narrow it.",
            )
            if (s.isShared) {
                Choice(
                    sharedLevels(alwaysDisabled),
                    commonLevel(visible.map { sharedLevelOf(d.mode, d.listed, d.sharedAlwaysOn, it.id) }), { l -> state.edit { it.setShared(ids, l) } }, description = "Access for all shown apps",
                )
            } else {
                Choice(
                    userLevels(ChoiceOption(UserLevel.Default, "Default"), alwaysDisabled),
                    commonLevel(visible.map { d.levels[it.id] ?: UserLevel.Default }), { l -> state.edit { it.setUser(ids, l) } }, description = "Access for all shown apps",
                )
            }
            TimersButton("Set timers", "Set timers for all shown apps", { state.bulkShared = AppTimers(); state.bulkUser = UserAppTimers(); state.bulkOpen = true }, enabled = !timersDisabled)
        }
    }
    if (state.bulkOpen) {
        val bulk = BulkTimers(ids.size) {
            if (s.isShared) state.edit { it.bulkTimers(ids, state.bulkShared) } else state.edit { it.bulkUserTimers(ids, state.bulkUser) }
            state.bulkOpen = false
            scope.launch { snackbar.showSnackbar("Timers set for ${ids.size} ${if (ids.size == 1) "app" else "apps"}. Save to keep them.") }
        }
        if (s.isShared) {
            SharedTimersDialog("bulk", "Timers for all shown apps", state.bulkShared, { state.bulkShared = it }, { state.bulkOpen = false }, enabled = !timersDisabled, bulk = bulk, noUsage = s.noUsage, why = whyNoTimers(s))
        } else {
            UserTimersDialog("bulk", "Timers for all shown apps", state.bulkUser, AppTimers(), { state.bulkUser = it }, { state.bulkOpen = false }, enabled = !timersDisabled, bulk = bulk, noUsage = s.noUsage, why = whyNoTimers(s))
        }
    }
}

/** One app: its access, and its timers in a sheet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppRowCard(state: PolicyEditorState, s: SavedPolicy, d: Draft, row: AppRow, sharedNow: me.sandstorm.ruthless.core.policy.EffectivePolicy, timers: AppTimers?, alwaysDisabled: Boolean) {
    val timersDisabled = !s.supports("rules_engine")
    val about = buildString {
        if (state.showPackages || row.label == row.id) append(row.id)
        if (row.unknown) append(" (not reported by any device)")
        if (!row.launchable) append(if (isEmpty()) "system" else " system")
    }
    // The install date gets a line of its own while the list is in that order.
    val installed = row.installedAt?.takeIf { state.show == Show.Recent }?.let { "Installed ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))}" }
    val small = listOfNotNull(installed, about.ifEmpty { null }).joinToString("\n")
    val timed = timers != null && (timers.limit != null || timers.windows.isNotEmpty())
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.animateContentSize(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowHeader({ AppBadge(row.title, row.id) }, row.title, small, if (timed) describeTimers(timers) else null) {
                // Lit when the app has a limit or a window.
                FilledTonalIconButton(
                    onClick = { state.timersApp = row.id },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(52.dp).semantics { contentDescription = "Timers for ${row.label}" },
                    colors = if (timed) IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                    else IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) { Icon(Icons.Filled.Timer, contentDescription = null) }
            }
            if (s.isShared) {
                Choice(
                    sharedLevels(alwaysDisabled),
                    sharedLevelOf(d.mode, d.listed, d.sharedAlwaysOn, row.id), { l -> state.edit { it.setShared(listOf(row.id), l) } }, description = "Access: ${row.label}",
                )
            } else {
                val default = when {
                    me.sandstorm.ruthless.core.policy.appAccess(sharedNow, row.id) == me.sandstorm.ruthless.core.policy.AppAccess.BLOCKED -> ChoiceOption(UserLevel.Default, "Default Block", tone = LevelTone.Block)
                    row.id in sharedNow.alwaysOnApps -> ChoiceOption(UserLevel.Default, "Default Always", tone = LevelTone.Always)
                    else -> ChoiceOption(UserLevel.Default, "Default Allow", tone = LevelTone.Allow)
                }
                Choice(
                    userLevels(default, alwaysDisabled),
                    d.levels[row.id] ?: UserLevel.Default, { l -> state.edit { it.setUser(listOf(row.id), l) } }, description = "Access for this User: ${row.label}",
                )
            }
        }
    }
    if (state.timersApp == row.id) {
        val close = { state.timersApp = null }
        val current = state.draft ?: d
        if (s.isShared) {
            SharedTimersDialog(row.id, row.title, current.timers[row.id] ?: AppTimers(), { v -> state.edit { it.copy(timers = it.timers + (row.id to v)) } }, close, enabled = !timersDisabled, noUsage = s.noUsage, why = whyNoTimers(s))
        } else {
            UserTimersDialog(
                row.id, row.title, current.userTimers[row.id] ?: UserAppTimers(), timersFromRules(s.shared.rules ?: emptyList())[row.id] ?: AppTimers(),
                { v -> state.edit { it.copy(userTimers = it.userTimers + (row.id to v)) } }, close, enabled = !timersDisabled, noUsage = s.noUsage, why = whyNoTimers(s),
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
 * and the penalties in force, with a way to take them back. Draws tiles of the group it sits in.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DockingDevices(s: SavedPolicy, docking: DockingInfo?, onRefresh: () -> Unit) {
    val app = LocalAdmin.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    if ("docking" !in s.features) SettingTile { Text("No device of this User reports the docking capability yet. Update its Guard.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    for (device in docking?.devices ?: emptyList()) {
        val status = docking?.statuses?.get(device.id)
        val last = status?.checks?.firstOrNull()
        DeviceRow(device, onChanged = onRefresh)
        SettingTile {
            Text(
                buildString {
                    append(if (status?.dockedSince != null) "Docked since ${formatTime(context, status.dockedSince)}" else "Not docked")
                    if (last != null) append(" · Last deadline: ${CHECK_RESULT[last.result] ?: last.result} (${formatTime(context, last.deadlineAt)})")
                },
                style = MaterialTheme.typography.bodyMedium,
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${if (p.type == me.sandstorm.ruthless.core.model.Penalty.Type.RESTRICTED_DAY) "Restricted day" else "${p.minutes} min off every limit"} for ${device.name}",
                        style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.error,
                    )
                    Text("Applies on the day that starts ${p.day}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ExTonalButton(onClick = {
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
