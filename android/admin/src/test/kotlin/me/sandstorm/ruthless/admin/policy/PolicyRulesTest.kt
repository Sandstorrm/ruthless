package me.sandstorm.ruthless.admin.policy

import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ports of server/src/lib/timer-rules.test.ts, volume-rules.test.ts and docking-rules.test.ts. */
class PolicyRulesTest {
    private fun limit(app: String, minutes: Int, id: String = "limit:$app", enabled: Boolean? = null) =
        Rule(id, "daily_limit", buildJsonObject { put("app", app); put("minutes", minutes) }, if (enabled == false) false else null)

    private fun sched(id: String, app: String, mode: String, days: List<Int>, from: String, to: String, enabled: Boolean? = null) = Rule(
        id, "schedule",
        buildJsonObject { put("app", app); put("mode", mode); put("days", JsonArray(days.map { JsonPrimitive(it) })); put("from", from); put("to", to) },
        if (enabled == false) false else null,
    )

    private fun win(id: String, mode: WindowMode, days: List<Int>, from: String, to: String) = TimeWindow(id, mode, days, from, to)
    private val other = Rule("vol", "volume_cap", buildJsonObject { put("maxPercent", 50) })

    // ---- shared timers ----

    @Test fun readsLimitsAndWindowsPerAppAndSkipsDisabledAndUnknownRules() {
        val t = timersFromRules(listOf(limit("yt", 30), sched("w1", "yt", "allow", listOf(1, 2), "15:00", "18:00"), limit("tt", 10, "x", false), other))
        assertEquals(listOf("yt"), t.keys.toList())
        assertEquals(AppTimers(30, listOf(win("w1", WindowMode.Allow, listOf(1, 2), "15:00", "18:00"))), t["yt"])
    }

    @Test fun writesTimersBackAndKeepsOtherRules() {
        val rules = listOf(other, limit("yt", 30))
        val t = mapOf("yt" to AppTimers(45, listOf(win("w1", WindowMode.Block, listOf(6, 5), "09:00", "12:00"))), "tt" to AppTimers())
        assertEquals(listOf(other, limit("yt", 45), sched("w1", "yt", "block", listOf(5, 6), "09:00", "12:00")), rulesFromTimers(t, rules))
    }

    @Test fun roundTripsAndDropsAnAppWithNoLimitAndNoWindows() {
        val rules = listOf(limit("yt", 30), sched("w1", "yt", "allow", listOf(1), "15:00", "18:00"), limit("tt", 20))
        assertEquals(rules, rulesFromTimers(timersFromRules(rules), rules))
        assertEquals(emptyList<Rule>(), rulesFromTimers(mapOf("yt" to AppTimers()), rules))
    }

    @Test fun theSmallestSharedLimitWins() {
        assertEquals(10, timersFromRules(listOf(limit("yt", 30), limit("yt", 10, "other")))["yt"]?.limit)
    }

    // ---- user timers ----

    private val sharedTimers = listOf(limit("yt", 30, "s-limit"), sched("w1", "yt", "allow", listOf(1, 2, 3, 4, 5), "15:00", "18:00"))

    @Test fun userFollowsTheSharedPolicyByDefault() {
        assertEquals(emptyMap<String, UserAppTimers>(), userTimersFromRules(emptyList(), sharedTimers))
        assertEquals(emptyList<Rule>(), userRulesFromTimers(mapOf("yt" to UserAppTimers()), emptyList(), sharedTimers))
    }

    @Test fun userLimitReusesTheSharedRulesIdSoItReplacesAndDoesNotAdd() {
        val rules = userRulesFromTimers(mapOf("yt" to UserAppTimers(UserLimit.Set(60))), emptyList(), sharedTimers)
        assertEquals(listOf(limit("yt", 60, "s-limit")), rules)
        assertEquals(UserLimit.Set(60), userTimersFromRules(rules, sharedTimers)["yt"]?.limit)
    }

    @Test fun aValueEqualToTheSharedOneWritesNothing() {
        assertEquals(emptyList<Rule>(), userRulesFromTimers(mapOf("yt" to UserAppTimers(UserLimit.Set(30))), emptyList(), sharedTimers))
    }

    @Test fun switchesTheSharedLimitOffForTheUser() {
        val rules = userRulesFromTimers(mapOf("yt" to UserAppTimers(UserLimit.None)), emptyList(), sharedTimers)
        assertEquals(listOf(limit("yt", 30, "s-limit", false)), rules)
        assertEquals(UserLimit.None, userTimersFromRules(rules, sharedTimers)["yt"]?.limit)
    }

    @Test fun usesAnOwnIdForALimitWhenTheSharedPolicyHasNoneAndIgnoresNone() {
        assertEquals(listOf(limit("tt", 10)), userRulesFromTimers(mapOf("tt" to UserAppTimers(UserLimit.Set(10))), emptyList(), sharedTimers))
        assertEquals(emptyList<Rule>(), userRulesFromTimers(mapOf("tt" to UserAppTimers(UserLimit.None)), emptyList(), sharedTimers))
    }

    @Test fun switchesASharedWindowOffAndAddsTheirOwn() {
        val own = win("mine", WindowMode.Block, listOf(7), "10:00", "11:00")
        val rules = userRulesFromTimers(mapOf("yt" to UserAppTimers(UserLimit.Default, listOf("w1"), listOf(own))), listOf(other), sharedTimers)
        assertEquals(listOf(other, sched("w1", "yt", "allow", listOf(1, 2, 3, 4, 5), "15:00", "18:00", false), sched("mine", "yt", "block", listOf(7), "10:00", "11:00")), rules)
        val back = userTimersFromRules(rules, sharedTimers)["yt"]!!
        assertEquals(listOf("w1"), back.off)
        assertEquals(listOf(own), back.own)
    }

    @Test fun describesDaysAndTimers() {
        assertEquals("Mon–Fri", describeDays(listOf(1, 2, 3, 4, 5)))
        assertEquals("Sat, Sun", describeDays(listOf(6, 7)))
        assertEquals("Every day", describeDays((1..7).toList()))
        assertEquals("Mon, Wed", describeDays(listOf(1, 3)))
        assertEquals("No limits", describeTimers(null))
        assertEquals("30 min/day · Only Mon–Fri 15:00–18:00", describeTimers(AppTimers(30, listOf(win("w", WindowMode.Allow, listOf(1, 2, 3, 4, 5), "15:00", "18:00")))))
        assertEquals("Blocked all day", describeTimers(AppTimers(0)))
    }

    @Test fun newWindowIdsAreNamedAfterTheAppAndDiffer() {
        val r = Random(1)
        val a = newWindowId("yt", r)
        val b = newWindowId("yt", r)
        assertTrue(a.startsWith("window:yt:") && a != b)
    }

    // ---- volume ----

    private fun cap(max: Int, phones: Int? = null, id: String = "volume", enabled: Boolean? = null) =
        Rule(id, "volume_cap", buildJsonObject { put("maxPercent", max); phones?.let { put("headphoneMaxPercent", it) } }, if (enabled == false) false else null)

    private val yt = limit("yt", 30)

    @Test fun readsTheVolumeCapAndSkipsADisabledOne() {
        assertEquals(VolumeCap(60, 40), volumeFromRules(listOf(yt, cap(60, 40))))
        assertNull(volumeFromRules(listOf(cap(60, null, "volume", false))))
        assertNull(volumeFromRules(listOf(yt)))
    }

    @Test fun writesTheVolumeCapKeepsOtherRulesAndRemovesIt() {
        assertEquals(listOf(yt, cap(50)), rulesWithVolume(listOf(yt), VolumeCap(50)))
        assertEquals(listOf(cap(50, null, "v1"), yt), rulesWithVolume(listOf(cap(60, 40, "v1"), yt), VolumeCap(50)))
        assertEquals(listOf(yt), rulesWithVolume(listOf(yt, cap(60)), null))
    }

    private val sharedVolume = listOf(cap(60, 40))

    @Test fun userVolumeIsDefaultWithNoRuleOrOneThatMatches() {
        assertEquals(UserVolume.Default, userVolumeFromRules(emptyList(), sharedVolume))
        assertEquals(UserVolume.Default, userVolumeFromRules(listOf(cap(60, 40)), sharedVolume))
    }

    @Test fun userVolumeIsOffWhenTheirRuleSwitchesTheSharedOneOff() {
        assertEquals(UserVolume.Off, userVolumeFromRules(listOf(cap(60, 40, "volume", false)), sharedVolume))
    }

    @Test fun userVolumeIsSetWithADifferentCapWithOrWithoutAShared() {
        assertEquals(UserVolume.Set(VolumeCap(30)), userVolumeFromRules(listOf(cap(30)), sharedVolume))
        assertEquals(UserVolume.Set(VolumeCap(30)), userVolumeFromRules(listOf(cap(30)), emptyList()))
    }

    @Test fun writesOffAsADisabledCopyOfTheSharedRule() {
        assertEquals(listOf(cap(60, 40, "volume", false)), userRulesWithVolume(emptyList(), UserVolume.Off, sharedVolume))
        val alone = userRulesWithVolume(emptyList(), UserVolume.Off, emptyList())
        assertEquals("volume", alone.single().id)
        assertEquals(false, alone.single().enabled)
        assertEquals(UserVolume.Off, userVolumeFromRules(alone, emptyList()))
        assertEquals(UserVolume.Off, userVolumeFromRules(alone, sharedVolume))
    }

    @Test fun writesSetUnderTheSharedRulesIdAndNothingWhenItMatches() {
        assertEquals(listOf(yt, cap(30, null, "v1")), userRulesWithVolume(listOf(yt), UserVolume.Set(VolumeCap(30)), listOf(cap(60, null, "v1"))))
        assertEquals(listOf(cap(30)), userRulesWithVolume(emptyList(), UserVolume.Set(VolumeCap(30)), emptyList()))
        assertEquals(emptyList<Rule>(), userRulesWithVolume(listOf(cap(30)), UserVolume.Set(VolumeCap(60, 40)), sharedVolume))
        assertEquals(emptyList<Rule>(), userRulesWithVolume(listOf(cap(30)), UserVolume.Default, sharedVolume))
    }

    @Test fun namesTheCaps() {
        assertEquals("No cap", describeVolume(null))
        assertEquals("Media 60%", describeVolume(VolumeCap(60)))
        assertEquals("Media 60%, headphones 40%", describeVolume(VolumeCap(60, 40)))
        assertEquals("Media 40%", describeVolume(VolumeCap(40, 70)))
    }

    // ---- docking ----

    private val cfg = DockingConfig("21:00", 45, PenaltyChoice.SubtractTime(20))

    private fun dockingRule(params: JsonObject, id: String = "docking", enabled: Boolean? = null) = Rule(id, "docking", params, if (enabled == false) false else null)

    @Test fun writesTheDockingRuleInTheSchemasShapeAndReadsItBack() {
        val rules = rulesWithDocking(listOf(yt), cfg)
        val expected = dockingRule(buildJsonObject {
            put("deadline", "21:00"); put("durationMinutes", 45)
            put("penalty", buildJsonObject { put("type", "subtract_time"); put("params", buildJsonObject { put("minutes", 20) }) })
        })
        assertEquals(listOf(yt, expected), rules)
        assertEquals(cfg, dockingFromRules(rules))
    }

    @Test fun leavesOutAZeroStayAndWritesARestrictedDayWithoutParams() {
        val rule = rulesWithDocking(emptyList(), DockingConfig("20:30", 0, PenaltyChoice.RestrictedDay)).single()
        assertEquals(buildJsonObject { put("deadline", "20:30"); put("penalty", buildJsonObject { put("type", "restricted_day") }) }, rule.params)
        assertEquals(DockingConfig("20:30", 0, PenaltyChoice.RestrictedDay), dockingFromRules(listOf(rule)))
    }

    @Test fun writesAndReadsARuleWithNoPenaltyAndDescribesIt() {
        val c = DockingConfig("20:30", 0, PenaltyChoice.None)
        val rule = rulesWithDocking(emptyList(), c).single()
        assertEquals(buildJsonObject { put("deadline", "20:30"); put("penalty", buildJsonObject { put("type", "none") }) }, rule.params)
        assertEquals(c, dockingFromRules(listOf(rule)))
        assertEquals("Docked at 20:30; no penalty", describeDocking(c))
    }

    @Test fun removesTheDockingRuleKeepsTheOthersAndKeepsItsPlaceWhenChanged() {
        assertEquals(listOf(yt), rulesWithDocking(rulesWithDocking(listOf(yt), cfg), null))
        val placed = rulesWithDocking(listOf(dockingRule(buildJsonObject {}), yt), FIRST_DOCKING)
        assertEquals(listOf("docking", "limit:yt"), placed.map { it.id })
    }

    private val sharedDocking = rulesWithDocking(emptyList(), cfg)

    @Test fun userDockingFollowsTheSharedRuleUnlessToldOtherwise() {
        assertEquals(UserDocking.Default, userDockingFromRules(emptyList(), sharedDocking))
        assertEquals(emptyList<Rule>(), userRulesWithDocking(emptyList(), UserDocking.Default, sharedDocking))
    }

    @Test fun switchesTheSharedDockingRuleOffById() {
        val user = userRulesWithDocking(emptyList(), UserDocking.Off, sharedDocking)
        assertEquals("docking", user.single().id)
        assertEquals(false, user.single().enabled)
        assertEquals(UserDocking.Off, userDockingFromRules(user, sharedDocking))
    }

    @Test fun replacesItWithAnOwnRuleUnderTheSameIdAndACopyWritesNothing() {
        val mine = cfg.copy(deadline = "20:00")
        val user = userRulesWithDocking(listOf(yt), UserDocking.Set(mine), sharedDocking)
        assertEquals("docking", user.first { it.type == "docking" }.id)
        assertEquals(UserDocking.Set(mine), userDockingFromRules(user, sharedDocking))
        assertEquals(emptyList<Rule>(), userRulesWithDocking(emptyList(), UserDocking.Set(cfg), sharedDocking))
    }

    @Test fun switchesOffEvenWithNoSharedRule() {
        val user = userRulesWithDocking(emptyList(), UserDocking.Off, emptyList())
        assertEquals(false, user.single().enabled)
        assertEquals(UserDocking.Off, userDockingFromRules(user, emptyList()))
        assertEquals(UserDocking.Off, userDockingFromRules(user, sharedDocking))
        assertNull(dockingFromRules(user))
    }

    @Test fun describesDocking() {
        assertEquals("No docking rule", describeDocking(null))
        assertEquals("Docked at 21:00 and for 45 min after; 20 min off the limits next day", describeDocking(cfg))
        assertEquals("Docked at 20:00; a restricted day next day", describeDocking(DockingConfig("20:00", 0, PenaltyChoice.RestrictedDay)))
    }
}
