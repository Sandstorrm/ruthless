package me.sandstorm.ruthless.admin.user

import kotlinx.serialization.Serializable

// What the User page reads from the Admin API. Times are epoch ms, durations are ms unless the name says minutes.

/** A timed grant running on one device. */
@Serializable
data class GrantState(val app: String, val endsAt: Long)

/** What one device last reported (`DeviceTimers` in `server/src/lib/timers.ts`). */
@Serializable
data class DeviceTimers(
    val deviceId: String,
    val day: String? = null,
    val usageMs: Map<String, Long> = emptyMap(),
    val grantedMs: Map<String, Long> = emptyMap(),
    val grants: List<GrantState> = emptyList(),
    val updatedAt: Long = 0,
)

/** `GET /api/admin/users/:id/timers`. */
@Serializable
data class UserTimers(
    val day: String? = null,
    val usageMs: Map<String, Long> = emptyMap(),
    val grantedMs: Map<String, Long> = emptyMap(),
    val devices: List<DeviceTimers> = emptyList(),
)

/** One counting day's time per app. */
@Serializable
data class UsageDay(val day: String, val apps: Map<String, Long> = emptyMap())

/** `GET /api/admin/users/:id/usage`: every day there is, today last. [reset] is when a day starts ("04:00"). */
@Serializable
data class UsageHistory(val today: String, val reset: String = "04:00", val days: List<UsageDay> = emptyList())

/** The same with `?day=`: that day hour by hour, from its reset. */
@Serializable
data class DayHours(val day: String, val hours: List<Map<String, Long>> = emptyList())

@Serializable
data class GrantApp(val id: String, val label: String)

/** `GET /api/admin/users/:id/timer-context`: what the Timers card needs besides the numbers. */
@Serializable
data class TimerContext(
    val apps: List<GrantApp> = emptyList(),
    /** Daily limit in minutes per app id. */
    val limits: Map<String, Int> = emptyMap(),
    val canGrant: Boolean = false,
    val grantsCount: Boolean = true,
)

@Serializable
data class SentTo(val deviceId: String, val commandId: String? = null, val online: Boolean = false)

/** The answer of `POST /api/admin/users/:id/grants`. */
@Serializable
data class GrantReply(val sent: List<SentTo> = emptyList())

@Serializable
data class DockingCheck(val ruleId: String, val deadlineAt: Long, val result: String, val checkedAt: Long = 0)

@Serializable
data class DockingPenalty(val id: String, val day: String, val type: String, val minutes: Int? = null)

/** One device's docking state (`dockingStatus` in `server/src/lib/docking.ts`). */
@Serializable
data class DockingStatus(
    val deviceId: String,
    val enabled: Boolean = true,
    val dockedSince: Long? = null,
    /** Newest first. */
    val checks: List<DockingCheck> = emptyList(),
    val penalties: List<DockingPenalty> = emptyList(),
)

/** `GET /api/admin/users/:id/docking`; a device that vanished meanwhile is `null`. */
@Serializable
data class DockingReply(val devices: List<DockingStatus?> = emptyList())

@Serializable
data class RuleHead(val id: String = "", val type: String = "")

@Serializable
data class EffectivePolicyHead(val rules: List<RuleHead> = emptyList())

/** The part of `GET /api/admin/users/:id` the page reads: whether the docking rule is on for this User now. */
@Serializable
data class UserDetail(val effective: EffectivePolicyHead = EffectivePolicyHead()) {
    val dockingOn: Boolean get() = effective.rules.any { it.type == "docking" }
}

// ---- Pure helpers (unit tested) ---------------------------------------------------------------------------------

const val MINUTE_MS = 60_000L

/** "12 min", "1 h 5 min", "45 s", as the panel's Timers card writes spans. */
fun span(ms: Long): String {
    val s = maxOf(0L, Math.round(ms / 1000.0))
    if (s < 60) return "$s s"
    val m = (s + 59) / 60
    return when {
        m < 60 -> "$m min"
        m % 60 != 0L -> "${m / 60} h ${m % 60} min"
        else -> "${m / 60} h"
    }
}

/** A grant to show: the app and when it ends. */
data class RunningGrant(val app: String, val endsAt: Long)

/**
 * One row per app: the latest end among the devices, with what was just asked for laid over it. [pending] maps an app to the
 * end time just asked for, `0` meaning revoked. Rows that have ended by [now] are left out, soonest end first.
 */
fun runningGrants(devices: List<DeviceTimers>, pending: Map<String, Long>, now: Long): List<RunningGrant> {
    val ends = HashMap<String, Long>()
    for (d in devices) for (g in d.grants) ends[g.app] = maxOf(ends[g.app] ?: 0L, g.endsAt)
    for ((app, endsAt) in pending) if (endsAt == 0L) ends.remove(app) else ends[app] = endsAt
    return ends.filter { it.value > now }.map { RunningGrant(it.key, it.value) }.sortedBy { it.endsAt }
}

/** The end time to show at once after asking: [action] is "start", "extend" or "revoke". */
fun pendingEnd(action: String, currentEnd: Long, minutes: Int, now: Long): Long = when (action) {
    "revoke" -> 0L
    "extend" -> maxOf(currentEnd, now) + minutes * MINUTE_MS
    else -> now + minutes * MINUTE_MS
}

/** Whether what the devices report has caught up with what was asked for. */
fun reportedCaughtUp(devices: List<DeviceTimers>, app: String, askedEnd: Long): Boolean {
    val got = devices.flatMap { it.grants }.filter { it.app == app }.maxOfOrNull { it.endsAt } ?: 0L
    return if (askedEnd == 0L) got == 0L else got >= askedEnd - 5000
}

/** One app's line for today under Usage. */
data class UsageRow(val app: String, val totalMs: Long, val grantedMs: Long, val limitMin: Int?, val out: Boolean, val extraMs: Long) {
    val normalMs: Long get() = totalMs - grantedMs
}

/**
 * The apps to list for today under Usage: those the page knows with at least a second used, and any with a limit; most used first.
 * Time used under a grant is split off only when grants count towards limits. [out] is true at or over the limit, unless a grant
 * is running for the app. [extraMs] is what a running grant still has left (the meter grows by it).
 */
fun usageRows(timers: UserTimers, known: Set<String>, limits: Map<String, Int>, grantsCount: Boolean, running: List<RunningGrant>, now: Long): List<UsageRow> {
    val grantedNow = running.associate { it.app to it.endsAt }
    return timers.usageMs.filter { (id, ms) -> (id in known && ms >= 1000) || id in limits }
        .entries.sortedByDescending { it.value }
        .map { (id, ms) ->
            val limit = limits[id]
            val granted = if (grantsCount) minOf(ms, timers.grantedMs[id] ?: 0L) else 0L
            UsageRow(
                app = id, totalMs = ms, grantedMs = granted, limitMin = limit,
                out = limit != null && ms >= limit * MINUTE_MS && id !in grantedNow,
                extraMs = maxOf(0L, (grantedNow[id] ?: 0L) - now),
            )
        }
}

/** "Not docked in time" and so on, as the panel words a check. */
fun checkResult(result: String): String = when (result) {
    "docked" -> "Docked in time"
    "missed" -> "Not docked in time"
    else -> "Not checked"
}

/** "Restricted day" or "30 min off every limit". */
fun penaltyTitle(p: DockingPenalty, deviceName: String): String =
    (if (p.type == "restricted_day") "Restricted day" else "${p.minutes} min off every limit") + " for $deviceName"

/** "1 device, 1 online." for the page's subtitle. */
fun devicesSummary(total: Int, online: Int): String =
    if (total == 0) "No devices paired yet." else "$total ${if (total == 1) "device" else "devices"}, $online online."
