package me.sandstorm.ruthless.core.rules

import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Time an app was in the foreground, from [start] to [end], in trusted epoch ms. */
data class Segment(val pkg: String, val start: Long, val end: Long)

/**
 * Foreground time per app for one counting [day] on this device. [countedUntil] is how far segments have been
 * counted, so a session that is counted while it runs and again when it closes only counts once.
 */
@Serializable
data class UsageState(
    val day: String = "",
    val perApp: Map<String, Long> = emptyMap(),
    /** The part of [perApp] that was used while a timed grant for that app was running. */
    val underGrant: Map<String, Long> = emptyMap(),
    val countedUntil: Long = 0,
) {
    /**
     * What counts towards daily limits: everything, or, when [grantsCount] is false, without the time used under a grant
     * (a grant is extra time outside the rules).
     */
    fun countable(grantsCount: Boolean): Map<String, Long> =
        if (grantsCount) perApp else perApp.mapValues { (app, ms) -> (ms - (underGrant[app] ?: 0L)).coerceAtLeast(0) }

    /** Starts a new day when [nowMs] has passed a reset. Never goes back to an earlier day. */
    fun rolled(nowMs: Long, zone: ZoneId, reset: String): UsageState {
        val key = dayKey(nowMs, zone, reset)
        return if (key > day) UsageState(day = key, countedUntil = countedUntil) else this
    }

    /**
     * Adds [segments] (in time order), skipping what was counted before and cutting at resets. [grants] say when each
     * app was under a timed grant, so that part is also noted in [underGrant].
     */
    fun add(segments: List<Segment>, zone: ZoneId, reset: String, grants: List<GrantWindow> = emptyList()): UsageState {
        var s = this
        for (seg in segments) {
            val from = maxOf(seg.start, s.countedUntil)
            if (seg.end <= from) continue
            for (part in splitSpans(from, seg.end, zone, reset)) {
                if (part.day > s.day) s = UsageState(day = part.day, countedUntil = s.countedUntil)
                if (part.day != s.day) continue
                val granted = GrantWindows.overlap(grants, seg.pkg, part.start, part.end)
                s = s.copy(
                    perApp = s.perApp + (seg.pkg to (s.perApp[seg.pkg] ?: 0L) + part.length),
                    underGrant = if (granted > 0) s.underGrant + (seg.pkg to (s.underGrant[seg.pkg] ?: 0L) + granted) else s.underGrant,
                )
            }
            s = s.copy(countedUntil = seg.end)
        }
        return s
    }
}
