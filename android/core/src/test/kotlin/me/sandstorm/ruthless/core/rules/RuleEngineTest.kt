package me.sandstorm.ruthless.core.rules

import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.EffectiveRestrictions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuleEngineTest {
    private val zone = ZoneId.of("UTC")
    private val min = 60_000L

    /** Thursday 2026-11-12 at [h]:[m], UTC. */
    private fun at(h: Int, m: Int = 0, day: Int = 12) = LocalDateTime.of(2026, 11, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun limit(app: String, minutes: Int, id: String = "limit:$app") =
        Rule(id, "daily_limit", buildJsonObject { put("app", app); put("minutes", minutes) })

    private fun schedule(app: String, days: List<Int>, from: String, to: String, mode: String? = null, id: String = "sched:$app:$from") =
        Rule(id, "schedule", buildJsonObject {
            put("app", app); put("from", from); put("to", to)
            put("days", JsonArray(days.map(::JsonPrimitive)))
            if (mode != null) put("mode", mode)
        })

    private fun policy(rules: List<Rule>, alwaysOn: Set<String> = emptySet(), reset: String = "04:00") = EffectivePolicy(
        mode = SharedPolicy.Mode.BLACKLIST, apps = emptySet(), blockedBehaviour = SharedPolicy.BlockedBehaviour.HIDDEN,
        whitelist = emptySet(), blacklist = emptySet(), showSystemApps = false, alwaysOnApps = alwaysOn, appSettings = emptyMap(),
        dailyResetTime = reset, playStoreWhileDocked = true, restrictions = EffectiveRestrictions(), rules = rules,
    )

    private fun ctx(rules: List<Rule>, now: Long, usage: Map<String, Long> = emptyMap(), others: Map<String, Long> = emptyMap(), fg: String? = null,
                    alwaysOn: Set<String> = emptySet(), penalty: Long = 0, restricted: Boolean = false) =
        RuleContext(policy(rules, alwaysOn), now, zone, usage, others, fg, penalty, restricted)

    private fun eval(c: RuleContext) = RuleEngine.evaluate(c)

    @Test fun `no rules block nothing`() {
        val v = eval(ctx(emptyList(), at(12)))
        assertEquals(emptyMap<String, BlockReason>(), v.blocked)
    }

    @Test fun `a limit blocks once the time is used`() {
        val rules = listOf(limit("yt", 30))
        assertNull(eval(ctx(rules, at(12), mapOf("yt" to 29 * min))).reasonFor("yt"))
        assertEquals(BlockReason.DAILY_LIMIT, eval(ctx(rules, at(12), mapOf("yt" to 30 * min))).reasonFor("yt"))
    }

    @Test fun `other devices count towards the limit`() {
        val rules = listOf(limit("yt", 30))
        val v = eval(ctx(rules, at(12), usage = mapOf("yt" to 10 * min), others = mapOf("yt" to 20 * min)))
        assertEquals(BlockReason.DAILY_LIMIT, v.reasonFor("yt"))
    }

    @Test fun `the smallest limit for an app wins`() {
        val rules = listOf(limit("yt", 60, "a"), limit("yt", 20, "b"))
        assertEquals(BlockReason.DAILY_LIMIT, eval(ctx(rules, at(12), mapOf("yt" to 25 * min))).reasonFor("yt"))
    }

    @Test fun `a penalty lowers the limit and never below zero`() {
        val rules = listOf(limit("yt", 30), limit("tt", 10))
        val v = eval(ctx(rules, at(12), mapOf("yt" to 16 * min), penalty = 15 * min))
        assertEquals(BlockReason.DAILY_LIMIT, v.reasonFor("yt"))
        assertEquals(BlockReason.DAILY_LIMIT, v.reasonFor("tt")) // 10 - 15 < 0: blocked from the start.
    }

    @Test fun `always-on apps bypass limits schedules and restricted days`() {
        val rules = listOf(limit("yt", 1), schedule("yt", listOf(4), "00:00", "23:59", "block"))
        val v = eval(ctx(rules, at(12), mapOf("yt" to 5 * min), alwaysOn = setOf("yt"), restricted = true))
        assertNull(v.reasonFor("yt"))
    }

    @Test fun `a restricted day blocks every app but the always-on ones`() {
        val v = eval(ctx(emptyList(), at(12), alwaysOn = setOf("maps"), restricted = true))
        assertEquals(BlockReason.RESTRICTED_DAY, v.reasonFor("anything"))
        assertNull(v.reasonFor("maps"))
    }

    @Test fun `an allow window only lets the app run inside it`() {
        val rules = listOf(schedule("yt", listOf(4), "15:00", "18:00"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(14, 59))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(15))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(17, 59))).reasonFor("yt"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(18))).reasonFor("yt"))
    }

    @Test fun `an allow window on other days blocks the app today`() {
        val rules = listOf(schedule("yt", listOf(6, 7), "09:00", "20:00")) // Weekend only.
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(12))).reasonFor("yt")) // A Thursday.
        assertNull(eval(ctx(rules, at(12, day = 14))).reasonFor("yt")) // The Saturday.
    }

    @Test fun `a block window suspends the app inside it`() {
        val rules = listOf(schedule("yt", listOf(4), "09:00", "15:00", "block"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(10))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(15))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(8))).reasonFor("yt"))
    }

    @Test fun `a block window wins over an open allow window`() {
        val rules = listOf(schedule("yt", listOf(4), "08:00", "20:00"), schedule("yt", listOf(4), "12:00", "13:00", "block", id = "lunch"))
        assertNull(eval(ctx(rules, at(11))).reasonFor("yt"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(12, 30))).reasonFor("yt"))
    }

    @Test fun `a window past midnight belongs to the day it starts on`() {
        val rules = listOf(schedule("yt", listOf(4), "22:00", "06:00", "block")) // Thursday 22:00 to Friday 06:00.
        assertNull(eval(ctx(rules, at(21))).reasonFor("yt"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(23))).reasonFor("yt"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(5, day = 13))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(7, day = 13))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(5))).reasonFor("yt")) // Thursday 05:00 is the tail of Wednesday's window, which is not on a listed day.
    }

    @Test fun `from equal to is a whole day`() {
        val rules = listOf(schedule("yt", listOf(4), "00:00", "00:00", "block"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(3))).reasonFor("yt"))
        assertEquals(BlockReason.SCHEDULE, eval(ctx(rules, at(23, 59))).reasonFor("yt"))
        assertNull(eval(ctx(rules, at(0, day = 13))).reasonFor("yt")) // Friday 00:00 is outside the Thursday window.
    }

    @Test fun `unknown rule types and unreadable params are ignored`() {
        val rules = listOf(Rule("x", "volume_cap", buildJsonObject { put("maxPercent", 50) }), Rule("y", "daily_limit", buildJsonObject { put("app", "yt") }))
        assertEquals(emptyMap<String, BlockReason>(), eval(ctx(rules, at(12))).blocked)
    }

    @Test fun `it looks again at the next reset by default`() {
        assertEquals(at(4, day = 13), eval(ctx(emptyList(), at(12))).nextChangeAt)
        assertEquals(at(4, day = 12), eval(ctx(emptyList(), at(3))).nextChangeAt)
    }

    @Test fun `it looks again when the foreground app runs out`() {
        val rules = listOf(limit("yt", 30))
        val v = eval(ctx(rules, at(12), mapOf("yt" to 10 * min), fg = "yt"))
        assertEquals(at(12, 20), v.nextChangeAt)
        // Not in the foreground: nothing is using the time.
        assertEquals(at(4, day = 13), eval(ctx(rules, at(12), mapOf("yt" to 10 * min), fg = "other")).nextChangeAt)
    }

    @Test fun `it looks again when a schedule opens or closes`() {
        val rules = listOf(schedule("yt", listOf(4), "15:00", "18:00"))
        assertEquals(at(15), eval(ctx(rules, at(12))).nextChangeAt)
        assertEquals(at(18), eval(ctx(rules, at(16))).nextChangeAt)
    }
}
