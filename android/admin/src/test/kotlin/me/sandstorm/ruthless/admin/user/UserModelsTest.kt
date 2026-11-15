package me.sandstorm.ruthless.admin.user

import me.sandstorm.ruthless.admin.net.AdminJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserModelsTest {
    private val min = MINUTE_MS

    @Test
    fun spanWritesLikeThePanel() {
        assertEquals("0 s", span(-5))
        assertEquals("45 s", span(45_000))
        assertEquals("1 min", span(60_000))
        assertEquals("2 min", span(61_000)) // Rounds up once past a minute.
        assertEquals("59 min", span(59 * min))
        assertEquals("1 h", span(60 * min))
        assertEquals("1 h 5 min", span(65 * min))
    }

    private fun dev(id: String, vararg grants: Pair<String, Long>) = DeviceTimers(id, grants = grants.map { GrantState(it.first, it.second) })

    @Test
    fun runningGrantsTakesTheLatestEndPerAppAndDropsEnded() {
        val devices = listOf(dev("a", "yt" to 5_000L, "maps" to 1_000L), dev("b", "yt" to 9_000L))
        assertEquals(listOf(RunningGrant("yt", 9_000)), runningGrants(devices, emptyMap(), now = 2_000))
    }

    @Test
    fun pendingOverridesWhatTheDevicesReport() {
        val devices = listOf(dev("a", "yt" to 9_000L))
        assertEquals(emptyList<RunningGrant>(), runningGrants(devices, mapOf("yt" to 0L), now = 1_000))
        assertEquals(listOf(RunningGrant("tt", 7_000), RunningGrant("yt", 20_000)), runningGrants(devices, mapOf("yt" to 20_000L, "tt" to 7_000L), now = 1_000))
    }

    @Test
    fun pendingEndForEachAction() {
        assertEquals(0L, pendingEnd("revoke", 9_000, 0, 1_000))
        assertEquals(1_000 + 5 * min, pendingEnd("start", 0, 5, 1_000))
        assertEquals(9_000 + 5 * min, pendingEnd("extend", 9_000, 5, 1_000))
        assertEquals(1_000 + 5 * min, pendingEnd("extend", 0, 5, 1_000)) // Nothing running: from now.
    }

    @Test
    fun reportedCaughtUpWithinFiveSeconds() {
        val devices = listOf(dev("a", "yt" to 10_000L))
        assertTrue(reportedCaughtUp(devices, "yt", 12_000))
        assertFalse(reportedCaughtUp(devices, "yt", 20_000))
        assertFalse(reportedCaughtUp(devices, "yt", 0))
        assertTrue(reportedCaughtUp(devices, "other", 0))
    }

    @Test
    fun usageRowsListKnownAppsAndLimitedOnesMostUsedFirst() {
        val timers = UserTimers(usageMs = mapOf("yt" to 30 * min, "maps" to 500, "svc" to 10 * min, "chrome" to 2 * min, "lim" to 0))
        val rows = usageRows(timers, known = setOf("yt", "maps", "chrome"), limits = mapOf("yt" to 60, "lim" to 5), grantsCount = true, running = emptyList(), now = 0)
        assertEquals(listOf("yt", "chrome", "lim"), rows.map { it.app }) // maps under a second, svc unknown.
        assertEquals(60, rows[0].limitMin)
        assertNull(rows[1].limitMin)
    }

    @Test
    fun usageRowsSplitGrantedTimeOnlyWhenGrantsCount() {
        val timers = UserTimers(usageMs = mapOf("yt" to 40 * min), grantedMs = mapOf("yt" to 100 * min))
        val counted = usageRows(timers, setOf("yt"), mapOf("yt" to 30), true, emptyList(), 0).single()
        assertEquals(40 * min, counted.grantedMs) // Capped at what was used.
        assertEquals(0L, counted.normalMs)
        val notCounted = usageRows(timers, setOf("yt"), mapOf("yt" to 30), false, emptyList(), 0).single()
        assertEquals(0L, notCounted.grantedMs)
    }

    @Test
    fun outOfTimeIsOffWhileAGrantRuns() {
        val timers = UserTimers(usageMs = mapOf("yt" to 30 * min))
        val limits = mapOf("yt" to 30)
        assertTrue(usageRows(timers, setOf("yt"), limits, true, emptyList(), 0).single().out)
        val running = listOf(RunningGrant("yt", 10 * min))
        val row = usageRows(timers, setOf("yt"), limits, true, running, now = 4 * min).single()
        assertFalse(row.out)
        assertEquals(6 * min, row.extraMs)
        assertFalse(usageRows(UserTimers(usageMs = mapOf("yt" to 29 * min)), setOf("yt"), limits, true, emptyList(), 0).single().out)
    }

    @Test
    fun decodesTheServersTimersWithUnknownFields() {
        val json = """{"day":"2026-11-14","usageMs":{"a":5},"grantedMs":{},"devices":[{"deviceId":"d1","day":"2026-11-14","usageMs":{"a":5},"grantedMs":{},"grants":[{"app":"a","endsAt":99}],"updatedAt":7,"extra":1}]}"""
        val t = AdminJson.decodeFromString(UserTimers.serializer(), json)
        assertEquals(99L, t.devices.single().grants.single().endsAt)
        assertEquals(mapOf("a" to 5L), t.usageMs)
        val empty = AdminJson.decodeFromString(UserTimers.serializer(), """{"day":null,"usageMs":{},"grantedMs":{},"devices":[]}""")
        assertNull(empty.day)
    }

    @Test
    fun decodesTheTimerContext() {
        val c = AdminJson.decodeFromString(TimerContext.serializer(), """{"apps":[{"id":"yt","label":"YouTube"}],"limits":{"yt":45},"canGrant":true,"grantsCount":false}""")
        assertEquals(45, c.limits["yt"])
        assertTrue(c.canGrant)
        assertFalse(c.grantsCount)
    }

    @Test
    fun decodesDockingStatusIncludingMissingDevices() {
        val json = """{"devices":[{"deviceId":"d1","enabled":false,"dockedSince":123,"checks":[{"ruleId":"docking","deadlineAt":5,"result":"missed","checkedAt":6}],"penalties":[{"id":"p1","day":"2026-11-15","type":"subtract_time","minutes":30}]},null]}"""
        val r = AdminJson.decodeFromString(DockingReply.serializer(), json)
        val d = r.devices[0]!!
        assertFalse(d.enabled)
        assertEquals(123L, d.dockedSince)
        assertEquals("Not docked in time", checkResult(d.checks.first().result))
        assertEquals("30 min off every limit for Tab", penaltyTitle(d.penalties.single(), "Tab"))
        assertNull(r.devices[1])
        assertEquals("Restricted day for Tab", penaltyTitle(DockingPenalty("p", "2026-11-15", "restricted_day"), "Tab"))
    }

    @Test
    fun dockingIsOnWhenTheEffectivePolicyHasADockingRule() {
        val on = AdminJson.decodeFromString(UserDetail.serializer(), """{"user":{"id":"u"},"effective":{"rules":[{"id":"docking","type":"docking","params":{}}]},"policy":{}}""")
        val off = AdminJson.decodeFromString(UserDetail.serializer(), """{"effective":{"rules":[{"id":"l","type":"daily_limit"}]}}""")
        assertTrue(on.dockingOn)
        assertFalse(off.dockingOn)
        assertFalse(AdminJson.decodeFromString(UserDetail.serializer(), "{}").dockingOn)
    }

    @Test
    fun devicesSummaryWording() {
        assertEquals("No devices paired yet.", devicesSummary(0, 0))
        assertEquals("1 device, 0 online.", devicesSummary(1, 0))
        assertEquals("3 devices, 2 online.", devicesSummary(3, 2))
    }

    /** Answers copied from the dev Server (`/api/admin/users/:id/timers` and `/docking`). */
    @Test
    fun decodesRealServerAnswers() {
        val timers = """{"day":"2026-11-14","usageMs":{"com.sec.android.app.launcher":2607343,"me.sandstorm.ruthless.guard":637771},"grantedMs":{},"devices":[{"deviceId":"cd27c3b9-6d10-4390-a9b1-d8bf8936f857","day":"2026-11-14","usageMs":{"com.sec.android.app.launcher":2607343,"me.sandstorm.ruthless.guard":637771},"grantedMs":{},"grants":[],"updatedAt":1794704419203}]}"""
        val t = AdminJson.decodeFromString(UserTimers.serializer(), timers)
        assertEquals(1, t.devices.size)
        assertEquals(637771L, t.usageMs["me.sandstorm.ruthless.guard"])
        val docking = """{"devices":[{"deviceId":"d4ec7729","enabled":true,"dockedSince":null,"checks":[],"penalties":[]},{"deviceId":"bdb45a40","enabled":false,"dockedSince":null,"checks":[],"penalties":[]}]}"""
        val d = AdminJson.decodeFromString(DockingReply.serializer(), docking)
        assertEquals(listOf(true, false), d.devices.map { it!!.enabled })
        assertNull(d.devices[0]!!.dockedSince)
    }
}
