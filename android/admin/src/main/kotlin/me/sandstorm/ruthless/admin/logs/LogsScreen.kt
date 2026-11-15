package me.sandstorm.ruthless.admin.logs

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.EmptyState
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberLoader

/** Keeps the filters over a rotation: the strings of the filter, in the order of [LogFilter]. */
private val FilterSaver: Saver<LogFilter, Any> = listSaver(
    save = { listOf(it.userId ?: "", it.deviceId ?: "", it.type ?: "", it.text, it.range.name) },
    restore = { LogFilter(it[0].ifEmpty { null }, it[1].ifEmpty { null }, it[2].ifEmpty { null }, it[3], TimeRange.valueOf(it[4])) },
)

/**
 * The panel's Logs page: everything the tablets report, newest first. Filters (User, device, event type, time range and a
 * search) apply as they are chosen; older entries load as the list is scrolled; the log chain alert has Dismiss all or
 * Dismiss these; pulling down or a change on the Server reloads it. [userId] starts the list on one User, as `/logs?userId=` does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(userId: String?, nav: AdminNav) {
    val app = LocalAdmin.current
    val client = app.client
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var filter by rememberSaveable(userId, stateSaver = FilterSaver) { mutableStateOf(LogFilter(userId = userId)) }
    var text by rememberSaveable { mutableStateOf(filter.text) }

    val filters = rememberLoader(filter.userId, filter.deviceId) { getAs<LogFilters>("/api/admin/logs/filters", filter.scope) }
    val apps = rememberLoader(live = false) { getAs<AppNames>("/api/admin/apps") }
    val pager = remember { LogPager(fetch = { q -> client.getAs<LogsPage>("/api/admin/logs", q).entries }) }

    LaunchedEffect(filter) { pager.start(filter) }
    LaunchedEffect(Unit) { app.events.changes.collect { pager.refresh() } }
    // The search box applies a moment after the last key, so typing does not ask the Server for every letter.
    LaunchedEffect(text) {
        if (text != filter.text) {
            if (text.isNotEmpty()) delay(400)
            filter = filter.copy(text = text)
        }
    }

    val loaded = (filters.state.value as? LoadState.Ready)?.value
    // A device of another User (the User changed, or an old link) would show nothing under a Device filter that cannot say so; drop it.
    LaunchedEffect(loaded) {
        if (loaded != null && filter.deviceId != null && loaded.deviceId == null && loaded.devices.none { it.id == filter.deviceId }) filter = filter.copy(deviceId = null)
    }
    val names = remember(loaded) { loaded?.users?.associate { it.id to it.name }.orEmpty() }
    val appLabels = remember(apps.state.value) { (apps.state.value as? LoadState.Ready)?.value?.apps?.associate { it.id to it.label }.orEmpty() }
    val appName: (String) -> String = remember(appLabels) { { pkg -> appLabels[pkg]?.takeIf { it.isNotEmpty() && it != pkg } ?: pkg } }

    var pulling by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<LogRow?>(null) }
    var dismissing by remember { mutableStateOf(false) }
    val zone = remember { ZoneId.systemDefault() }

    Screen(title = "Logs", subtitle = "Everything the tablets report, newest first") {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 520.dp
            PullToRefreshBox(
                isRefreshing = pulling,
                onRefresh = {
                    scope.launch {
                        pulling = true
                        filters.reload()
                        val failed = if (pager.failure != null) { pager.start(filter); pager.failure } else pager.refresh()
                        if (failed != null) snackbar.showSnackbar("Could not refresh: $failed")
                        pulling = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LogList(
                        modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
                        pager = pager,
                        wide = wide,
                        zone = zone,
                        names = names,
                        appName = appName,
                        flagGroups = loaded?.flagGroups.orEmpty(),
                        filterBar = {
                            LogFilterBar(
                                filters = filterSpecs(filter, loaded) { filter = it },
                                text = text,
                                onText = { text = it },
                                active = filter.active || text.isNotBlank(),
                                onReset = { text = ""; filter = LogFilter() },
                                wide = wide,
                            )
                        },
                        dismissing = dismissing,
                        onDismissFlags = {
                            scope.launch {
                                dismissing = true
                                try {
                                    val body = buildJsonObject { filter.userId?.let { put("userId", it) }; filter.deviceId?.let { put("deviceId", it) } }
                                    val n = AdminJson.decodeFromJsonElement(Dismissed.serializer(), client.post("/api/admin/logs/flags/dismiss", body)).dismissed
                                    snackbar.showSnackbar(dismissedMessage(n))
                                    filters.reload()
                                    pager.refresh()
                                } catch (e: IOException) {
                                    snackbar.showSnackbar("Could not dismiss: ${e.readable()}")
                                } finally {
                                    dismissing = false
                                }
                            }
                        },
                        scope = filter,
                        onOpen = { opened = it },
                        onRetry = { scope.launch { pager.start(filter) } },
                    )
                }
            }
        }
    }

    opened?.let { e -> LogEntrySheet(e, describeEvent(e.type, e.data, appName), names[e.userId], zone, onDismiss = { opened = null }) }
}

/** The four filters of the bar, each an "all" choice and then what the Server knows. A choice applies at once. */
private fun filterSpecs(filter: LogFilter, loaded: LogFilters?, set: (LogFilter) -> Unit): List<FilterSpec> {
    val devices = loaded?.devices.orEmpty().filter { filter.userId == null || it.userId == filter.userId }
    return listOf(
        FilterSpec("User", listOf(FilterOption(null, "All Users")) + loaded?.users.orEmpty().map { FilterOption(it.id, it.name) }, filter.userId) { set(filter.withUser(it)) },
        FilterSpec("Device", listOf(FilterOption(null, "All devices")) + devices.map { FilterOption(it.id, it.name) }, filter.deviceId) { set(filter.copy(deviceId = it)) },
        FilterSpec("Event type", listOf(FilterOption(null, "All events")) + EVENT_TYPES.map { FilterOption(it, eventLabel(it)) }, filter.type) { set(filter.copy(type = it)) },
        FilterSpec("Time", TimeRange.entries.map { FilterOption(if (it == TimeRange.All) null else it.name, it.label) }, filter.range.takeIf { it != TimeRange.All }?.name) {
            set(filter.copy(range = it?.let(TimeRange::valueOf) ?: TimeRange.All))
        },
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LogList(
    modifier: Modifier,
    pager: LogPager,
    wide: Boolean,
    zone: ZoneId,
    names: Map<String, String>,
    appName: (String) -> String,
    flagGroups: List<FlagGroup>,
    filterBar: @Composable () -> Unit,
    dismissing: Boolean,
    onDismissFlags: () -> Unit,
    scope: LogFilter,
    onOpen: (LogRow) -> Unit,
    onRetry: () -> Unit,
) {
    val entries = pager.entries
    val days = remember(entries, zone) { groupByDay(entries, zone) }
    val today = LocalDate.now(zone)
    val listState = rememberLazyListState()
    // A new filter starts at the top.
    LaunchedEffect(pager.filter) { listState.scrollToItem(0) }

    LazyColumn(modifier, state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
        item(key = "filters") { Box(Modifier.padding(bottom = 12.dp)) { filterBar() } }
        if (flagGroups.isNotEmpty()) {
            item(key = "alert") { FlagAlert(flagGroups, names, zone, dismissLabel(scope, flagTotal(flagGroups)), dismissing, onDismissFlags, Modifier.padding(bottom = 12.dp)) }
        }
        when {
            pager.loading -> item(key = "loading") { Centered { LoadingIndicator() } }
            pager.failure != null -> item(key = "failed") {
                Centered {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Could not load", style = MaterialTheme.typography.titleLarge)
                        Text(pager.failure.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
                        OutlinedButton(onClick = onRetry) { Text("Try again") }
                    }
                }
            }
            entries.isEmpty() -> item(key = "empty") { EmptyState("No events match", "Try a different User, device, search or time range.") }
            else -> {
                item(key = "summary") {
                    Text(shownSummary(entries.size, pager.more), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                }
                for (day in days) {
                    dayEntries(day, today, wide, zone, names, appName, onOpen)
                }
                item(key = "footer") { Footer(pager) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.dayEntries(
    day: DayGroup,
    today: LocalDate,
    wide: Boolean,
    zone: ZoneId,
    names: Map<String, String>,
    appName: (String) -> String,
    onOpen: (LogRow) -> Unit,
) {
    stickyHeader(key = "day-${day.date}", contentType = "day") {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Text(
                dayLabel(day.date, today),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp).semantics { heading() },
            )
        }
    }
    val count = day.entries.size
    for ((i, e) in day.entries.withIndex()) {
        item(key = e.key, contentType = "entry") {
            Column(Modifier.padding(bottom = if (i == count - 1) 0.dp else 2.dp)) {
                LogEntryRow(e, describeEvent(e.type, e.data, appName), names[e.userId], zone, wide, groupShape(i, count), onClick = { onOpen(e) })
            }
        }
    }
}

/** The end of the list: older entries loading as it is scrolled to, or why they did not. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Footer(pager: LogPager) {
    val scope = rememberCoroutineScope()
    when {
        pager.moreFailure != null -> Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Could not load older events: ${pager.moreFailure}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch { pager.retryMore() } }) { Text("Try again") }
        }
        pager.more -> {
            // Shown only when the list has been scrolled to its end, so this is the moment to ask for the next page.
            LaunchedEffect(pager.entries.size) { pager.loadMore() }
            Centered(Modifier.height(96.dp)) { LoadingIndicator() }
        }
    }
}

@Composable
private fun Centered(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { content() }
}

/** The log chain alert: the problems still open, and a button that dismisses them (the flags and entries stay on the record). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FlagAlert(groups: List<FlagGroup>, names: Map<String, String>, zone: ZoneId, dismissLabel: String, dismissing: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Log chain problems: ${flagTotal(groups)} open", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "The log chain on these devices has a gap or a break. The entries are kept, because a broken chain is worth reading. Dismissing only stops this alert; the flags and entries stay, and the dismissal is logged.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                for (g in groups) {
                    val line = flagLine(g, names[g.userId])
                    Text(flagText(line, zone), style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    Button(onClick = onDismiss, enabled = !dismissing, colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)) { Text(dismissLabel) }
                }
            }
        }
    }
}

private fun flagText(line: FlagLine, zone: ZoneId): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.who) }
    append(" ${line.text} ${fullTime(line.foundAt, zone)}")
}
