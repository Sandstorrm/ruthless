package me.sandstorm.ruthless.admin.user

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.delay
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.fadingEdges
import me.sandstorm.ruthless.admin.ui.fadingEdgesAcross
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader

/** The panel's eight app colours (globals.css, `--viz-1` to `--viz-8`), for a light and for a dark card. Past eight, grey. */
private val VizLight = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647).map(::Color)
private val VizDark = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF, 0xFFEB6263).map(::Color)
private const val REFRESH_MS = 60_000L
/** The round numbers a chart can top out at, in minutes. */
private val TOPS = listOf(15, 30, 60, 120, 180, 240, 360, 480, 720, 960, 1440).map { it * 60_000L }
private val ColumnHeight = 144.dp

private fun topFor(max: Long) = TOPS.firstOrNull { it >= max } ?: max
private fun axisLabel(ms: Long): String = when {
    ms >= 3_600_000 -> "${(ms / 3_600_000.0).toString().removeSuffix(".0")}h"
    ms % 60_000 == 0L -> "${ms / 60_000}m"
    else -> ""
}
private fun hourName(h: Int) = "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "AM" else "PM"}"
private fun dayName(day: String, today: String): String {
    val date = LocalDate.parse(day)
    return when (day) {
        today -> "Today"
        LocalDate.parse(today).minusDays(1).toString() -> "Yesterday"
        else -> "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.US)}"
    }
}
private fun what(apps: Map<String, Long>) = apps.values.sum().let { if (it < 1000) "nothing" else span(it) }

/**
 * Time in apps, as in the panel: a bar for every day there is, scrolled sideways with today at the right, each cut into the
 * apps that took the time. A tap on a day shows its hours, a tap on an hour just that hour. The apps are listed underneath
 * with their colours, in a box that scrolls. [todayRows] are today's from the devices' reports, which run ahead of the logs.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun UsageChart(userId: String, liveDay: String?, liveUsage: Map<String, Long>, labels: Map<String, String>, limits: Map<String, Int>, todayRows: List<UsageRow>) {
    val loader = rememberLoader(userId) { getAs<UsageHistory>("/api/admin/users/$userId/usage") }
    LaunchedEffect(userId) {
        while (true) {
            delay(REFRESH_MS)
            loader.reload()
        }
    }
    val history = (loader.state.value as? LoadState.Ready)?.value ?: return
    var picked by rememberSaveable(userId) { mutableStateOf<String?>(null) }
    var byHour by rememberSaveable(userId) { mutableStateOf(false) }
    var hour by rememberSaveable(userId) { mutableStateOf<Int?>(null) }
    var hours by remember { mutableStateOf<DayHours?>(null) }
    val shownDay = picked ?: history.today
    val client = rememberClient()
    LaunchedEffect(shownDay, byHour, history) {
        if (!byHour) return@LaunchedEffect
        try {
            hours = client.getAs<DayHours>("/api/admin/users/$userId/usage", mapOf("day" to shownDay))
        } catch (_: IOException) {
            // The next refresh asks again.
        }
    }

    fun known(apps: Map<String, Long>) = apps.filter { (id, ms) -> (id in labels && ms >= 1000) || id in limits }
    val days = history.days.map { d -> UsageDay(d.day, known(if (d.day == history.today && liveDay == history.today) liveUsage else d.apps)) }
    // Colours go by how much each app was used over all the days, so they stay put while days and hours are looked at.
    val totals = mutableMapOf<String, Long>()
    for (d in days) for ((id, ms) in d.apps) totals[id] = (totals[id] ?: 0) + ms
    val order = totals.keys.sortedByDescending { totals[it] }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val other = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val color = { id: String -> (if (dark) VizDark else VizLight).getOrNull(order.indexOf(id)) ?: other }

    val day = days.firstOrNull { it.day == shownDay } ?: days.lastOrNull() ?: return
    val ofDay = hours?.takeIf { it.day == shownDay }?.hours?.map(::known)
    val inHour = hour?.takeIf { byHour }?.let { ofDay?.getOrNull(it) }
    val resetHour = history.reset.take(2).toIntOrNull() ?: 4
    val clock = { i: Int -> (resetHour + i) % 24 }
    val max = topFor(maxOf(1L, (if (byHour) ofDay.orEmpty() else days.map { it.apps }).maxOfOrNull { it.values.sum() } ?: 1L))
    val line = MaterialTheme.colorScheme.outlineVariant
    val gridlines = Modifier.drawBehind {
        for (y in listOf(0f, ColumnHeight.toPx() / 2, ColumnHeight.toPx())) drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            val at = hour
            val title = if (byHour && at != null) "${hourName(clock(at))} to ${hourName(clock(at + 1))}" else dayName(shownDay, history.today)
            Text("$title · ${what(inHour ?: day.apps)}", style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
            if (byHour) ExTextButton(onClick = { byHour = false; hour = null }) { Text("All days") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(32.dp).height(ColumnHeight)) {
                Text(axisLabel(max), style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.TopEnd))
                Text(axisLabel(max / 2), style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterEnd))
            }
            if (!byHour) {
                // Laid out from the right, so it opens at today and new days need no scrolling to.
                val scroll = rememberLazyListState()
                LazyRow(Modifier.weight(1f).fadingEdgesAcross(scroll).then(gridlines), state = scroll, reverseLayout = true) {
                    items(days.asReversed(), key = { it.day }) { d ->
                        val date = LocalDate.parse(d.day)
                        val month = date.month.getDisplayName(TextStyle.SHORT, Locale.US)
                        UsageBar(
                            d.apps, max, order, color, selected = d.day == shownDay, width = 40.dp,
                            label = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US).take(2) + "\n" + (if (d.day == days.first().day || date.dayOfMonth == 1) month else "${date.dayOfMonth}"),
                            name = "${dayName(d.day, history.today)}: ${what(d.apps)}. Show its hours.",
                        ) { picked = d.day.takeIf { it != history.today }; hour = null; byHour = true }
                    }
                }
            } else {
                Row(Modifier.weight(1f).then(gridlines)) {
                    ofDay.orEmpty().forEachIndexed { i, apps ->
                        UsageBar(
                            apps, max, order, color, selected = hour == i, width = null, modifier = Modifier.weight(1f),
                            label = if (i % 6 == 0) "${if (clock(i) % 12 == 0) 12 else clock(i) % 12}${if (clock(i) < 12) "a" else "p"}" else "",
                            name = "${hourName(clock(i))}: ${what(apps)}",
                        ) { hour = if (hour == i) null else i }
                    }
                }
            }
        }
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 256.dp).fadingEdges(list), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!byHour || hour == null) {
                if (shownDay == history.today) {
                    items(todayRows, key = { it.app }) { r -> Swatched(color(r.app)) { UsageItem(labels[r.app] ?: r.app, r) } }
                    if (todayRows.isEmpty()) item { Text("Nothing used yet today.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp)) }
                } else {
                    plainRows(day.apps, labels, color, "Nothing used that day.")
                }
            } else {
                plainRows(inHour.orEmpty(), labels, color, "Nothing used in this hour.")
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.plainRows(apps: Map<String, Long>, labels: Map<String, String>, color: (String) -> Color, empty: String) {
    if (apps.isEmpty()) item { Text(empty, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp)) }
    items(apps.entries.sortedByDescending { it.value }.map { it.key to it.value }, key = { it.first }) { (id, ms) ->
        Swatched(color(id)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(labels[id] ?: id, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(span(ms), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** A list row behind its app's colour. */
@Composable
private fun Swatched(color: Color, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Box(Modifier.padding(start = 12.dp).weight(1f)) { content() }
    }
}

/** One bar, cut into its apps: the most used of all at the bottom. Round at the data end, a 2 dp gap between apps. */
@Composable
private fun UsageBar(
    apps: Map<String, Long>, max: Long, order: List<String>, color: (String) -> Color, selected: Boolean, width: androidx.compose.ui.unit.Dp?,
    label: String, name: String, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val total = apps.values.sum()
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.then(if (width != null) Modifier.width(width) else Modifier).clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.surfaceContainerHighest else Color.Transparent)
            .clickable(onClick = onClick).semantics { contentDescription = name; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(ColumnHeight).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            if (total > 0) {
                Column(
                    Modifier.fillMaxHeight(minOf(1f, total.toFloat() / max)).fillMaxWidth().padding(horizontal = if (width != null) 8.dp else 1.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Top to bottom, so the last in order comes first.
                    for (id in order.asReversed()) {
                        val ms = apps[id] ?: 0
                        if (ms > 0) Box(Modifier.fillMaxWidth().weight(ms.toFloat()).background(color(id)))
                    }
                }
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, minLines = 2, softWrap = false)
    }
}
