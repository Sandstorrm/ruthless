package me.sandstorm.ruthless.core.rules

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** "HH:mm" as in the schema. */
fun parseTime(hm: String): LocalTime = LocalTime.parse(hm)

/** When the counting day that [nowMs] falls in began. A day runs from [reset] to the next [reset] in [zone]. */
fun dayStart(nowMs: Long, zone: ZoneId, reset: String): ZonedDateTime {
    val z = Instant.ofEpochMilli(nowMs).atZone(zone)
    val start = z.toLocalDate().atTime(parseTime(reset)).atZone(zone)
    return if (start.isAfter(z)) z.toLocalDate().minusDays(1).atTime(parseTime(reset)).atZone(zone) else start
}

/** The day [nowMs] counts in, named by the date it started on (`2026-11-12`). */
fun dayKey(nowMs: Long, zone: ZoneId, reset: String): String = dayStart(nowMs, zone, reset).toLocalDate().toString()

/** The first reset after [nowMs], epoch ms. */
fun nextReset(nowMs: Long, zone: ZoneId, reset: String): Long =
    dayStart(nowMs, zone, reset).toLocalDate().plusDays(1).atTime(parseTime(reset)).atZone(zone).toInstant().toEpochMilli()

/** A stretch of time that lies inside one counting [day]. */
data class DaySpan(val day: String, val start: Long, val end: Long) {
    val length: Long get() = end - start
}

/** Cuts the span [startMs, endMs) at every reset, in order. */
fun splitSpans(startMs: Long, endMs: Long, zone: ZoneId, reset: String): List<DaySpan> {
    val parts = ArrayList<DaySpan>()
    var from = startMs
    while (from < endMs) {
        val to = minOf(endMs, nextReset(from, zone, reset))
        parts += DaySpan(dayKey(from, zone, reset), from, to)
        from = to
    }
    return parts
}

/** Like [splitSpans], with just each part's day and length. */
fun splitByDay(startMs: Long, endMs: Long, zone: ZoneId, reset: String): List<Pair<String, Long>> =
    splitSpans(startMs, endMs, zone, reset).map { it.day to it.length }
