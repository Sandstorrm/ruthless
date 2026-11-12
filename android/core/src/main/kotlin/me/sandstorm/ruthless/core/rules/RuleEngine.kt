package me.sandstorm.ruthless.core.rules

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.decodeFromJsonElement
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.DailyLimitParams
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.ScheduleParams
import me.sandstorm.ruthless.core.policy.EffectivePolicy

/** Why a rule blocks an app. */
enum class BlockReason { DAILY_LIMIT, SCHEDULE, RESTRICTED_DAY }

/** Everything the engine reads. Times are trusted epoch ms (see [TrustedClock]). */
data class RuleContext(
    val policy: EffectivePolicy,
    val nowMs: Long,
    val zone: ZoneId,
    /** Foreground time per app today on this device. */
    val usageMs: Map<String, Long>,
    /** What the User's other devices last reported for the same day. */
    val othersMs: Map<String, Long> = emptyMap(),
    /** The app in the foreground right now, if any. Its limit decides when to look again. */
    val foreground: String? = null,
    /** Taken off every daily limit today (an action such as "subtract time"). */
    val penaltyMs: Long = 0,
    /** Only always-on apps work until the next reset. */
    val restrictedDay: Boolean = false,
)

/**
 * What the rules say right now. [blocked] names apps a limit or schedule blocks (never always-on apps);
 * a restricted day blocks every other app too, see [reasonFor]. [nextChangeAt] is when to ask again.
 */
data class RuleVerdict(
    val blocked: Map<String, BlockReason>,
    val alwaysOn: Set<String>,
    val restrictedDay: Boolean,
    val nextChangeAt: Long?,
) {
    fun reasonFor(pkg: String): BlockReason? = when {
        pkg in alwaysOn -> null
        restrictedDay -> BlockReason.RESTRICTED_DAY
        else -> blocked[pkg]
    }
}

/**
 * The rule modules (schema/RULES.md): `daily_limit` and `schedule`. Pure: it takes a [RuleContext] and returns a
 * [RuleVerdict], so it is unit tested without a tablet. Rules of an unknown type, or with params it cannot read, are ignored.
 * Grants are not decided here: a running grant beats everything, so the Enforcer checks them first.
 */
object RuleEngine {
    const val DAILY_LIMIT = "daily_limit"
    const val SCHEDULE = "schedule"
    private const val MINUTE_MS = 60_000L

    fun evaluate(ctx: RuleContext): RuleVerdict {
        val p = ctx.policy
        val limits = limitsOf(p.rules)
        val schedules = schedulesOf(p.rules)
        val blocked = HashMap<String, BlockReason>()
        var next = nextReset(ctx.nowMs, ctx.zone, p.dailyResetTime)

        fun soonest(t: Long) { if (t > ctx.nowMs && t < next) next = t }

        for ((app, minutes) in limits) {
            if (app in p.alwaysOnApps) continue
            val left = minutes * MINUTE_MS - ctx.penaltyMs - used(ctx, app)
            if (left <= 0) blocked[app] = BlockReason.DAILY_LIMIT
            else if (app == ctx.foreground) soonest(ctx.nowMs + left)
        }
        for ((app, windows) in schedules) {
            if (app in p.alwaysOnApps) continue
            if (scheduleBlocks(windows, ctx.nowMs, ctx.zone)) blocked.putIfAbsent(app, BlockReason.SCHEDULE)
            windows.forEach { w -> boundaries(w, ctx.nowMs, ctx.zone).forEach(::soonest) }
        }
        return RuleVerdict(blocked, p.alwaysOnApps, ctx.restrictedDay, next)
    }

    private fun used(ctx: RuleContext, app: String) = (ctx.usageMs[app] ?: 0L) + (ctx.othersMs[app] ?: 0L)

    /** The smallest limit per app, in minutes. */
    private fun limitsOf(rules: List<Rule>): Map<String, Int> {
        val result = HashMap<String, Int>()
        for (r in rules) {
            if (r.type != DAILY_LIMIT) continue
            val params = decode<DailyLimitParams>(r) ?: continue
            result[params.app] = minOf(result[params.app] ?: Int.MAX_VALUE, params.minutes.coerceAtLeast(0))
        }
        return result
    }

    private fun schedulesOf(rules: List<Rule>): Map<String, List<ScheduleParams>> =
        rules.filter { it.type == SCHEDULE }.mapNotNull { decode<ScheduleParams>(it) }.groupBy { it.app }

    private inline fun <reified T> decode(rule: Rule): T? = try {
        GuardJson.decodeFromJsonElement<T>(rule.params)
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Block windows win; otherwise an app with allow windows is blocked outside all of them. */
    private fun scheduleBlocks(windows: List<ScheduleParams>, nowMs: Long, zone: ZoneId): Boolean {
        val (block, allow) = windows.partition { it.mode == ScheduleParams.Mode.BLOCK }
        if (block.any { isOpen(it, nowMs, zone) }) return true
        return allow.isNotEmpty() && allow.none { isOpen(it, nowMs, zone) }
    }

    /** A window opens at `from` on one of its days and closes at `to`, past midnight if `to` is not after `from`. */
    private fun span(w: ScheduleParams, date: LocalDate, zone: ZoneId): Pair<Long, Long>? {
        if (date.dayOfWeek.value !in w.days) return null
        val from = parseTime(w.from)
        val to = parseTime(w.to)
        val start = date.atTime(from).atZone(zone).toInstant().toEpochMilli()
        val end = (if (to.isAfter(from)) date.atTime(to) else date.plusDays(1).atTime(to)).atZone(zone).toInstant().toEpochMilli()
        return start to end
    }

    private fun isOpen(w: ScheduleParams, nowMs: Long, zone: ZoneId): Boolean {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        // A window is at most a day long, so it opened today or yesterday.
        return listOf(today, today.minusDays(1)).any { d -> span(w, d, zone)?.let { (s, e) -> nowMs in s until e } == true }
    }

    /** Every time a window opens or closes in the next week, so the engine knows when to look again. */
    private fun boundaries(w: ScheduleParams, nowMs: Long, zone: ZoneId): List<Long> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return (-1L..8L).mapNotNull { span(w, today.plusDays(it), zone) }.flatMap { listOf(it.first, it.second) }.filter { it > nowMs }
    }
}
