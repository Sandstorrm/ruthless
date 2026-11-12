package me.sandstorm.ruthless.core.rules

import kotlinx.serialization.Serializable

/** A timed grant for [app] from [start] to [end] (trusted epoch ms), kept so usage during it can be told apart. */
@Serializable
data class GrantWindow(val app: String, val start: Long, val end: Long)

/**
 * The history of timed grants, as plain functions on a list. [Grants] holds what is running now; this keeps what already ended
 * too, until the usage inside it has been counted, so time used under a grant is known exactly.
 */
object GrantWindows {
    /** [app] is granted from [start] to [end]. A window for the app that was still open is cut off at [start]. */
    fun opened(windows: List<GrantWindow>, app: String, start: Long, end: Long): List<GrantWindow> =
        windows.map { if (it.app == app && it.end > start) it.copy(end = maxOf(it.start, start)) else it } + GrantWindow(app, start, end)

    /** The running window for [app] now ends at [end]. */
    fun extended(windows: List<GrantWindow>, app: String, now: Long, end: Long): List<GrantWindow> {
        val i = windows.indexOfLast { it.app == app && it.start <= now && it.end > now }
        return if (i < 0) windows else windows.toMutableList().also { it[i] = it[i].copy(end = end) }
    }

    /** The running window for [app] ends at [now]. */
    fun revoked(windows: List<GrantWindow>, app: String, now: Long): List<GrantWindow> =
        windows.map { if (it.app == app && it.start <= now && it.end > now) it.copy(end = now) else it }

    /** How much of [from, to) lies inside a window for [app]. Windows of one app do not overlap. */
    fun overlap(windows: List<GrantWindow>, app: String, from: Long, to: Long): Long =
        windows.filter { it.app == app }.sumOf { (minOf(to, it.end) - maxOf(from, it.start)).coerceAtLeast(0) }

    /** Drops windows that ended before [countedUntil]: nothing left to count there. */
    fun pruned(windows: List<GrantWindow>, countedUntil: Long): List<GrantWindow> = windows.filter { it.end > countedUntil }
}
