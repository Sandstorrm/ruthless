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
data class UsageState(val day: String = "", val perApp: Map<String, Long> = emptyMap(), val countedUntil: Long = 0) {
    /** Starts a new day when [nowMs] has passed a reset. Never goes back to an earlier day. */
    fun rolled(nowMs: Long, zone: ZoneId, reset: String): UsageState {
        val key = dayKey(nowMs, zone, reset)
        return if (key > day) UsageState(day = key, countedUntil = countedUntil) else this
    }

    /** Adds [segments] (in time order), skipping what was counted before and cutting at resets. */
    fun add(segments: List<Segment>, zone: ZoneId, reset: String): UsageState {
        var s = this
        for (seg in segments) {
            val from = maxOf(seg.start, s.countedUntil)
            if (seg.end <= from) continue
            for ((key, ms) in splitByDay(from, seg.end, zone, reset)) {
                if (key > s.day) s = UsageState(day = key, countedUntil = s.countedUntil)
                if (key == s.day) s = s.copy(perApp = s.perApp + (seg.pkg to (s.perApp[seg.pkg] ?: 0L) + ms))
            }
            s = s.copy(countedUntil = seg.end)
        }
        return s
    }
}
