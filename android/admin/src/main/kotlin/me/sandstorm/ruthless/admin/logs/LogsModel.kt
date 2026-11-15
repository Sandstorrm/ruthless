package me.sandstorm.ruthless.admin.logs

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// What the Logs screen reads and sends: the JSON of `GET /api/admin/logs`, `GET /api/admin/logs/filters` and
// `POST /api/admin/logs/flags/dismiss`, and the rules for turning the filters into a query, paging and grouping by day.

/** One entry as `GET /api/admin/logs` lists it (`listLogs` in `server/src/lib/logs.ts`). `ts` is epoch ms. */
@Serializable
data class LogRow(
    val deviceId: String,
    val deviceName: String,
    val userId: String,
    val seq: Long,
    val ts: Long,
    val type: String,
    val data: JsonObject = JsonObject(emptyMap()),
) {
    /** Unique in a listing, and what a list keeps its place by. */
    val key: String get() = "$deviceId/$seq"

    /** Where a page ends, for the next request (`logCursor`): `ts.seq.deviceId`. The seq may be negative (the Server's own entries). */
    val cursor: String get() = "$ts.$seq.$deviceId"
}

@Serializable
data class LogsPage(val entries: List<LogRow> = emptyList())

/** Open chain problems of one kind on one device (`FlagGroup`). */
@Serializable
data class FlagGroup(
    val deviceId: String,
    val deviceName: String,
    val userId: String,
    val kind: String,
    val count: Int,
    val firstSeq: Long,
    val lastSeq: Long,
    val latestAt: Long,
)

@Serializable
data class FilterUser(val id: String, val name: String)

@Serializable
data class FilterDevice(val id: String, val userId: String, val name: String)

/** `GET /api/admin/logs/filters`: what the filter menus and the log chain alert are made of. */
@Serializable
data class LogFilters(
    val users: List<FilterUser> = emptyList(),
    val devices: List<FilterDevice> = emptyList(),
    val deviceId: String? = null,
    val flagGroups: List<FlagGroup> = emptyList(),
)

/** `GET /api/admin/apps`, as far as the Logs need it: names for package names. */
@Serializable
data class AppName(val id: String, val label: String)

@Serializable
data class AppNames(val apps: List<AppName> = emptyList())

@Serializable
data class Dismissed(val dismissed: Int = 0)

/** How far back the list goes. The panel has no such filter; the API's `since` makes it possible. */
enum class TimeRange(val label: String, private val millis: Long?) {
    All("Any time", null),
    Hour("Last hour", 60 * 60_000L),
    Day("Last 24 hours", 24 * 60 * 60_000L),
    Week("Last 7 days", 7 * 24 * 60 * 60_000L),
    Month("Last 30 days", 30 * 24 * 60 * 60_000L);

    /** The `since` of a query made at [now]: only entries newer than this. */
    fun since(now: Long): Long? = millis?.let { now - it }
}

/** What the filter bar says. [text] is the search box. */
data class LogFilter(
    val userId: String? = null,
    val deviceId: String? = null,
    val type: String? = null,
    val text: String = "",
    val range: TimeRange = TimeRange.All,
) {
    /** True when anything narrows the list, so Reset has something to do. */
    val active: Boolean get() = userId != null || deviceId != null || type != null || text.isNotBlank() || range != TimeRange.All

    /** Another User: the device belonged to the old one, so it goes (the panel's `clears={["deviceId"]}`). */
    fun withUser(id: String?): LogFilter = if (id == userId) this else copy(userId = id, deviceId = null)

    /** The query of `GET /api/admin/logs`: [limit] entries, those after [cursor] when paging. */
    fun query(now: Long, limit: Int, cursor: String? = null): Map<String, String?> = mapOf(
        "userId" to userId,
        "deviceId" to deviceId,
        "type" to type,
        "q" to text.trim().ifEmpty { null },
        "since" to range.since(now)?.toString(),
        "cursor" to cursor,
        "limit" to limit.toString(),
    )

    /** The scope the log chain alert and its Dismiss button cover: the same User and device. */
    val scope: Map<String, String?> get() = mapOf("userId" to userId, "deviceId" to deviceId)
}

/** Entries per page. One more is asked for, to know whether older ones exist. */
const val PAGE = 100

/** Newest first: by ts, then seq, then device, the Server's order. Positive when [a] comes after [b] in the list. */
fun compareListing(a: LogRow, b: LogRow): Int {
    if (a.ts != b.ts) return b.ts.compareTo(a.ts)
    if (a.seq != b.seq) return b.seq.compareTo(a.seq)
    return b.deviceId.compareTo(a.deviceId)
}

/** The list after a reload of its first page: [fresh] replaces the top, and what was loaded further down stays (so scrolling is not lost). */
data class Merged(val entries: List<LogRow>, val more: Boolean)

fun mergeFirstPage(old: List<LogRow>, oldMore: Boolean, fresh: List<LogRow>, freshMore: Boolean, since: Long? = null): Merged {
    if (!freshMore || fresh.isEmpty()) return Merged(fresh, false)
    val last = fresh.last()
    val tail = old.filter { compareListing(it, last) > 0 && (since == null || it.ts > since) }
    return Merged(fresh + tail, if (tail.isEmpty()) true else oldMore)
}

/** Entries of one local day. */
data class DayGroup(val date: LocalDate, val entries: List<LogRow>)

fun groupByDay(entries: List<LogRow>, zone: ZoneId): List<DayGroup> {
    val days = mutableListOf<Pair<LocalDate, MutableList<LogRow>>>()
    for (e in entries) {
        val day = Instant.ofEpochMilli(e.ts).atZone(zone).toLocalDate()
        if (days.lastOrNull()?.first != day) days += day to mutableListOf()
        days.last().second += e
    }
    return days.map { DayGroup(it.first, it.second) }
}

/** "Today", "Yesterday", otherwise "Saturday, Nov 14" (with the year when it is not this one). */
fun dayLabel(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> DateTimeFormatter.ofPattern(if (date.year == today.year) "EEEE, MMM d" else "EEEE, MMM d, yyyy", locale).format(date)
}

fun clockTime(ts: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(Instant.ofEpochMilli(ts))

/** Date and time, as the panel's `LocalTime` writes it. */
fun fullTime(ts: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone).format(Instant.ofEpochMilli(ts))

// ---- The log chain alert -----------------------------------------------------------------------------------------

private val FLAG_KINDS = mapOf(
    "gap" to "Entries are missing",
    "bad_hash" to "Hash does not match",
    "bad_prev_hash" to "Chain is broken",
    "clock_moved_back" to "Clock moved back",
)

/** One line of the alert: [who] ("Ada, Tablet:") in bold, then [text] and the time found. */
data class FlagLine(val who: String, val text: String, val foundAt: Long)

fun flagLine(g: FlagGroup, userName: String?): FlagLine {
    val kind = FLAG_KINDS[g.kind] ?: g.kind
    val where = if (g.count == 1) "at entry ${g.firstSeq}" else "${g.count} times (entries ${g.firstSeq} to ${g.lastSeq})"
    return FlagLine("${userName ?: "?"}, ${g.deviceName}:", "$kind $where, ${if (g.count == 1) "found" else "latest found"}", g.latestAt)
}

fun flagTotal(groups: List<FlagGroup>): Int = groups.sumOf { it.count }

/** "Dismiss all 5" for everyone, "Dismiss these 2" when a User or device is chosen. */
fun dismissLabel(scope: LogFilter, total: Int): String = "${if (scope.userId != null || scope.deviceId != null) "Dismiss these" else "Dismiss all"} $total"

fun dismissedMessage(n: Int): String = if (n == 1) "Dismissed 1 problem." else "Dismissed $n problems."

/** "100 events shown, older ones below". */
fun shownSummary(shown: Int, more: Boolean): String = "$shown ${if (shown == 1) "event" else "events"} shown${if (more) ", older ones below" else ""}"
