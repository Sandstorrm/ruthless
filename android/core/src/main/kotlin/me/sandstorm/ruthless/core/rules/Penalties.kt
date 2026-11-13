package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.Penalty

/** What the penalties of one counting day add up to, in the engine's terms ([RuleContext.penaltyMs] and [RuleContext.restrictedDay]). */
data class DayPenalty(val subtractMs: Long = 0, val restrictedDay: Boolean = false)

/**
 * The Server hands the Guard the penalties a device earned for missing a docking deadline (schema/RULES.md, "Penalties").
 * Only the ones named for the counting day the Guard is in apply: `subtract_time` amounts add up, and one `restricted_day`
 * is enough. A penalty of an unknown type is ignored.
 */
object Penalties {
    private const val MINUTE_MS = 60_000L

    fun forDay(penalties: List<Penalty>?, day: String): DayPenalty {
        var subtract = 0L
        var restricted = false
        for (p in penalties.orEmpty()) {
            if (p.day != day) continue
            when (p.type) {
                Penalty.Type.SUBTRACT_TIME -> subtract += (p.minutes ?: 0).coerceAtLeast(0) * MINUTE_MS
                Penalty.Type.RESTRICTED_DAY -> restricted = true
            }
        }
        return DayPenalty(subtract, restricted)
    }
}
