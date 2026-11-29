package me.sandstorm.ruthless.admin.logs

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalDockClearance
import me.sandstorm.ruthless.admin.ui.LocalScreenTone
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.rememberTurn
import me.sandstorm.ruthless.admin.ui.springIn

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
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
            // The table-like columns need room for the sentence; below this a tablet gets the same cards as a phone.
            val columns = maxWidth >= 840.dp
            val pull = rememberPullToRefreshState()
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
                state = pull,
                indicator = { PullToRefreshDefaults.LoadingIndicator(state = pull, isRefreshing = pulling, modifier = Modifier.align(Alignment.TopCenter)) },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LogList(
                        modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
                        pager = pager,
                        wide = columns,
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
        FilterSpec("User", listOf(FilterOption(null, "All Users")) + loaded?.users.orEmpty().map { FilterOption(it.id, it.name, FilterPicture.User) }, filter.userId) { set(filter.withUser(it)) },
        FilterSpec("Device", listOf(FilterOption(null, "All devices")) + devices.map { FilterOption(it.id, it.name, FilterPicture.Device) }, filter.deviceId) { set(filter.copy(deviceId = it)) },
        FilterSpec("Event type", listOf(FilterOption(null, "All events")) + EVENT_TYPES.map { FilterOption(it, eventLabel(it), FilterPicture.Event) }, filter.type) { set(filter.copy(type = it)) },
        FilterSpec("Time", TimeRange.entries.map { FilterOption(if (it == TimeRange.All) null else it.name, it.label, FilterPicture.Time) }, filter.range.takeIf { it != TimeRange.All }?.name) {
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
    // Entries spring in the first time they are shown for a filter, not again each time they are scrolled back into view.
    val seen = remember(pager.filter) { HashSet<String>() }

    // The list runs under the floating dock, so its end needs the dock's clearance.
    LazyColumn(modifier, state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = LocalDockClearance.current)) {
        item(key = "filters") { Box(Modifier.padding(bottom = 12.dp)) { filterBar() } }
        if (flagGroups.isNotEmpty()) {
            item(key = "alert") { FlagAlert(flagGroups, names, zone, dismissLabel(scope, flagTotal(flagGroups)), dismissing, onDismissFlags, Modifier.animateItem().padding(bottom = 12.dp)) }
        }
        when {
            pager.loading -> item(key = "loading") { Centered { ContainedLoadingIndicator(Modifier.size(72.dp)) } }
            pager.failure != null -> item(key = "failed") {
                Centered {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Could not load", style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold)
                        Text(pager.failure.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp))
                        ExTonalButton(onClick = onRetry) { Text("Try again") }
                    }
                }
            }
            entries.isEmpty() -> item(key = "empty") { NoEvents() }
            else -> {
                item(key = "summary") {
                    Text(
                        shownSummary(entries.size, pager.more),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.animateItem().padding(start = 12.dp),
                    )
                }
                for (day in days) {
                    dayEntries(day, today, wide, zone, names, appName, seen, onOpen)
                }
                item(key = "footer") { Footer(pager) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
private fun LazyListScope.dayEntries(
    day: DayGroup,
    today: LocalDate,
    wide: Boolean,
    zone: ZoneId,
    names: Map<String, String>,
    appName: (String) -> String,
    seen: MutableSet<String>,
    onOpen: (LogRow) -> Unit,
) {
    // The day's name in a bold pill in the page's tone. Behind it the page color fades out, so cards dissolve as they pass under.
    stickyHeader(key = "day-${day.date}", contentType = "day") {
        val tone = LocalScreenTone.current
        val surface = MaterialTheme.colorScheme.surface
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to surface, 0.7f to surface.copy(alpha = 0.9f), 1f to surface.copy(alpha = 0f))).padding(top = 6.dp, bottom = 12.dp)) {
            Surface(Modifier.semantics { heading() }, shape = CircleShape, color = tone.container(), contentColor = tone.onContainer()) {
                Text(dayLabel(day.date, today), style = MaterialTheme.typography.titleSmallEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
            }
        }
    }
    val count = day.entries.size
    for ((i, e) in day.entries.withIndex()) {
        item(key = e.key, contentType = "entry") {
            val firstTime = remember { seen.add(e.key) }
            LogEntryRow(
                e, describeEvent(e.type, e.data, appName), names[e.userId], zone, wide, first = i == 0, last = i == count - 1, onClick = { onOpen(e) },
                modifier = Modifier
                    .animateItem()
                    .padding(bottom = if (i == count - 1) 0.dp else 3.dp)
                    .then(if (firstTime) Modifier.springIn(i) else Modifier),
            )
        }
    }
}

/** The end of the list: older entries loading as it is scrolled to (a wavy bar), or why they did not. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Footer(pager: LogPager) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    when {
        pager.moreFailure != null -> Surface(Modifier.fillMaxWidth().padding(top = 16.dp), shape = RoundedCornerShape(28.dp), color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Could not load older events: ${pager.moreFailure}", style = MaterialTheme.typography.bodyLarge)
                ExTonalButton(onClick = { scope.launch { pager.retryMore() } }) { Text("Try again") }
            }
        }
        pager.more -> {
            // Shown only when the list has been scrolled to its end, so this is the moment to ask for the next page.
            LaunchedEffect(pager.entries.size) { pager.loadMore() }
            Surface(Modifier.fillMaxWidth().padding(top = 16.dp), shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHigh) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Loading older events", style = MaterialTheme.typography.labelLargeEmphasized, color = scheme.onSurfaceVariant)
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) { content() }
}

/** The list has nothing to show for these filters. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NoEvents() {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShapeBadge("no events", LocalScreenTone.current, size = 112.dp) { Icon(Icons.Filled.Search, contentDescription = null, tint = LocalScreenTone.current.onContainer(), modifier = Modifier.size(48.dp)) }
        Text("No events match", style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        Text("Try a different User, device, search or time range.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * The log chain alert, an error-toned hero: the problems still open and a prominent button that dismisses them (the flags
 * and entries stay on the record).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FlagAlert(groups: List<FlagGroup>, names: Map<String, String>, zone: ZoneId, dismissLabel: String, dismissing: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val turn = rememberTurn(50)
    var explained by rememberSaveable { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(scheme.errorContainer)) {
        Blob(MaterialShapes.Burst, 220.dp, scheme.error.copy(alpha = 0.14f), Alignment.TopEnd, 70.dp, (-80).dp, turn)
        Blob(MaterialShapes.Sunny, 150.dp, scheme.error.copy(alpha = 0.10f), Alignment.BottomStart, (-50).dp, 60.dp, -turn * 1.3f)
        Column(
            Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(MaterialShapes.Burst.toShape()).background(scheme.error), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.onError, modifier = Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("${flagTotal(groups)} open", style = MaterialTheme.typography.headlineLargeEmphasized, fontWeight = FontWeight.Bold, color = scheme.onErrorContainer)
                    Text("Log chain problems", style = MaterialTheme.typography.titleSmallEmphasized, color = scheme.onErrorContainer)
                }
                FilledTonalIconButton(
                    onClick = { explained = !explained },
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = scheme.onErrorContainer.copy(alpha = 0.14f), contentColor = scheme.onErrorContainer),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(if (explained) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = if (explained) "Hide the explanation" else "What does this mean?")
                }
            }
            if (explained) {
                Text(
                    "The log chain on these devices has a gap or a break. The entries are kept, because a broken chain is worth reading. Dismissing only stops this alert; the flags and entries stay, and the dismissal is logged.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for ((i, g) in groups.withIndex()) {
                    val line = flagLine(g, names[g.userId])
                    Text(
                        flagText(line, zone),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth().clip(groupShape(i, groups.size)).background(scheme.surfaceContainerLowest.copy(alpha = 0.5f)).padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            Button(
                onClick = onDismiss,
                enabled = !dismissing,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
            ) {
                Text(dismissLabel, style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
}

private fun flagText(line: FlagLine, zone: ZoneId): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.who) }
    append(" ${line.text} ${fullTime(line.foundAt, zone)}")
}
