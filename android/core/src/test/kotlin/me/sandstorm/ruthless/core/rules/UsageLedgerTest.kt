package me.sandstorm.ruthless.core.rules

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageLedgerTest {
    private val zone = ZoneId.of("UTC")
    private fun at(h: Int, m: Int = 0, s: Int = 0, day: Int = 12) = LocalDateTime.of(2026, 11, day, h, m, s).atZone(zone).toInstant().toEpochMilli()
    private val sec = 1_000L

    @Test fun `days start at the reset time`() {
        assertEquals("2026-11-12", dayKey(at(4), zone, "04:00"))
        assertEquals("2026-11-11", dayKey(at(3, 59, 59), zone, "04:00"))
        assertEquals("2026-11-12", dayKey(at(23), zone, "04:00"))
        assertEquals("2026-11-12", dayKey(at(1, day = 13), zone, "04:00"))
        assertEquals(at(4, day = 13), nextReset(at(23), zone, "04:00"))
        assertEquals(at(4, day = 12), nextReset(at(3), zone, "04:00"))
    }

    @Test fun `a span is cut at the reset`() {
        val parts = splitByDay(at(3, 59), at(4, 2), zone, "04:00")
        assertEquals(listOf("2026-11-11" to 60 * sec, "2026-11-12" to 120 * sec), parts)
    }

    @Test fun `segments add up per app`() {
        val s = UsageState().add(listOf(Segment("a", at(10), at(10, 5)), Segment("b", at(10, 5), at(10, 6)), Segment("a", at(10, 6), at(10, 8))), zone, "04:00")
        assertEquals("2026-11-12", s.day)
        assertEquals(mapOf("a" to 7 * 60 * sec, "b" to 60 * sec), s.perApp)
    }

    @Test fun `a session counted while it runs is not counted again when it closes`() {
        var s = UsageState().add(listOf(Segment("a", at(10), at(10, 3))), zone, "04:00") // Still running at 10:03.
        s = s.add(listOf(Segment("a", at(10), at(10, 5))), zone, "04:00") // It closed at 10:05.
        assertEquals(5 * 60 * sec, s.perApp["a"])
    }

    @Test fun `a session across the reset is split between the days`() {
        val s = UsageState(day = "2026-11-11", perApp = mapOf("a" to 10 * sec), countedUntil = at(3, 50))
            .add(listOf(Segment("a", at(3, 50), at(4, 10))), zone, "04:00")
        assertEquals("2026-11-12", s.day)
        assertEquals(mapOf("a" to 10 * 60 * sec), s.perApp) // Only the part after 04:00 belongs to today.
    }

    @Test fun `a new day starts empty`() {
        val s = UsageState(day = "2026-11-11", perApp = mapOf("a" to 99L), countedUntil = at(20)).rolled(at(5), zone, "04:00")
        assertEquals(UsageState(day = "2026-11-12", countedUntil = at(20)), s)
    }

    @Test fun `it never goes back to an earlier day`() {
        val s = UsageState(day = "2026-11-12", perApp = mapOf("a" to 5L)).rolled(at(12, day = 11), zone, "04:00")
        assertEquals(mapOf("a" to 5L), s.perApp)
    }
}
