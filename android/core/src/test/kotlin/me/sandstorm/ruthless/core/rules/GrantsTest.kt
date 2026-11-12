package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.GrantState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrantsTest {
    private val min = 60_000L

    @Test fun `a grant runs for its minutes`() {
        val g = Grants.start(emptyList(), "yt", 15, now = 1_000)
        assertEquals(listOf(GrantState("yt", 1_000 + 15 * min)), g)
        assertEquals(1, Grants.running(g, 1_000 + 15 * min - 1).size)
        assertEquals(0, Grants.running(g, 1_000 + 15 * min).size)
    }

    @Test fun `starting again replaces the running grant`() {
        val g = Grants.start(Grants.start(emptyList(), "yt", 15, 0), "yt", 5, 2 * min)
        assertEquals(listOf(GrantState("yt", 7 * min)), g)
    }

    @Test fun `grants for other apps are kept and ended ones dropped`() {
        val g = Grants.start(Grants.start(emptyList(), "old", 1, 0), "yt", 10, 5 * min)
        assertEquals(listOf(GrantState("yt", 15 * min)), g)
    }

    @Test fun `extending adds to the end time`() {
        val g = Grants.extend(Grants.start(emptyList(), "yt", 10, 0), "yt", 5, 3 * min)
        assertEquals(listOf(GrantState("yt", 15 * min)), g)
    }

    @Test fun `there is nothing to extend after the end`() {
        assertNull(Grants.extend(Grants.start(emptyList(), "yt", 10, 0), "yt", 5, 10 * min))
        assertNull(Grants.extend(emptyList(), "yt", 5, 0))
    }

    @Test fun `revoking removes only that app`() {
        val g = Grants.revoke(Grants.start(Grants.start(emptyList(), "yt", 10, 0), "tt", 10, 0), "yt", 1)
        assertEquals(listOf("tt"), g.map { it.app })
    }

    private val sec = 1_000L

    @Test fun `usage under a grant is told apart and can be left out of the limit`() {
        val zone = java.time.ZoneId.of("UTC")
        val base = java.time.LocalDateTime.of(2026, 11, 12, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val windows = GrantWindows.opened(emptyList(), "yt", base, base + 60 * sec)
        // YouTube is open from 10:00:00 to 10:00:14 (14 s, all under the grant) and again from 10:02 to 10:02:10 (no grant).
        val s = UsageState().add(
            listOf(Segment("yt", base, base + 14 * sec), Segment("yt", base + 120 * sec, base + 130 * sec)), zone, "04:00", windows,
        )
        assertEquals(24 * sec, s.perApp["yt"])
        assertEquals(14 * sec, s.underGrant["yt"])
        assertEquals(24 * sec, s.countable(grantsCount = true)["yt"])
        assertEquals(10 * sec, s.countable(grantsCount = false)["yt"])
    }

    @Test fun `a session that starts before the grant and runs into it is split at the grant`() {
        val zone = java.time.ZoneId.of("UTC")
        val base = java.time.LocalDateTime.of(2026, 11, 12, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val windows = GrantWindows.opened(emptyList(), "yt", base + 10 * sec, base + 40 * sec)
        val s = UsageState().add(listOf(Segment("yt", base, base + 30 * sec)), zone, "04:00", windows)
        assertEquals(30 * sec, s.perApp["yt"])
        assertEquals(20 * sec, s.underGrant["yt"])
    }

    @Test fun `grant windows follow start, extend and revoke`() {
        var w = GrantWindows.opened(emptyList(), "yt", 0, 60 * sec)
        w = GrantWindows.extended(w, "yt", now = 10 * sec, end = 120 * sec)
        assertEquals(120 * sec, GrantWindows.overlap(w, "yt", 0, 500 * sec))
        w = GrantWindows.revoked(w, "yt", now = 30 * sec)
        assertEquals(30 * sec, GrantWindows.overlap(w, "yt", 0, 500 * sec))
        // Starting again cuts a window that was still open.
        w = GrantWindows.opened(GrantWindows.opened(emptyList(), "yt", 0, 100 * sec), "yt", 40 * sec, 90 * sec)
        assertEquals(90 * sec, GrantWindows.overlap(w, "yt", 0, 500 * sec))
        assertEquals(0L, GrantWindows.overlap(w, "tt", 0, 500 * sec))
    }

    @Test fun `old windows are dropped once counted`() {
        val w = listOf(GrantWindow("a", 0, 10), GrantWindow("b", 5, 100))
        assertEquals(listOf(GrantWindow("b", 5, 100)), GrantWindows.pruned(w, 50))
    }
}
