package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageSessionsTest {
    private fun run(vararg events: UsageEvent, settleAt: Long? = null): Pair<List<UsageSession>, SessionTracker> {
        val t = SessionTracker()
        val out = ArrayList<UsageSession>()
        events.forEach { out += t.feed(it) }
        if (settleAt != null) out += t.settle(settleAt)
        return out to t
    }

    private fun ev(pkg: String, kind: UsageKind, time: Long) = UsageEvent(pkg, kind, time)

    @Test fun oneAppFromOpenToSwitch() {
        val (s, t) = run(ev("a", UsageKind.RESUMED, 1000), ev("a", UsageKind.PAUSED, 5000), ev("b", UsageKind.RESUMED, 5010))
        assertEquals(listOf(UsageSession("a", 1000, 5000)), s)
        assertEquals("b", t.open?.pkg)
    }

    @Test fun movingBetweenScreensOfOneAppIsOneSession() {
        val (s, _) = run(
            ev("a", UsageKind.RESUMED, 1000), ev("a", UsageKind.PAUSED, 4000), ev("a", UsageKind.RESUMED, 4005),
            ev("a", UsageKind.PAUSED, 9000), ev("a", UsageKind.SCREEN_OFF, 9500),
        )
        assertEquals(listOf(UsageSession("a", 1000, 9000)), s)
    }

    @Test fun screenOffEndsTheSession() {
        val (s, t) = run(ev("a", UsageKind.RESUMED, 1000), ev("a", UsageKind.SCREEN_OFF, 7000))
        assertEquals(listOf(UsageSession("a", 1000, 7000)), s)
        assertNull(t.open)
    }

    @Test fun shutdownEndsTheSession() {
        val (s, _) = run(ev("a", UsageKind.RESUMED, 1000), ev("a", UsageKind.SHUTDOWN, 3000))
        assertEquals(listOf(UsageSession("a", 1000, 3000)), s)
    }

    @Test fun stillOpenSessionsAreCarriedNotReported() {
        val (s, t) = run(ev("a", UsageKind.RESUMED, 1000), settleAt = 99_000)
        assertEquals(emptyList<UsageSession>(), s)
        assertEquals(OpenSession("a", 1000), t.open)
    }

    @Test fun aPausedAppClosesOnceNobodyTakesOver() {
        val (s, t) = run(ev("a", UsageKind.RESUMED, 1000), ev("a", UsageKind.PAUSED, 6000), settleAt = 6500)
        assertEquals(emptyList<UsageSession>(), s)
        assertEquals(listOf(UsageSession("a", 1000, 6000)), t.settle(9100))
        assertNull(t.open)
    }

    @Test fun eventsForAnAppThatIsNotOpenAreIgnored() {
        val (s, t) = run(ev("b", UsageKind.PAUSED, 500), ev("a", UsageKind.RESUMED, 1000), ev("b", UsageKind.PAUSED, 1100))
        assertEquals(emptyList<UsageSession>(), s)
        assertEquals(OpenSession("a", 1000), t.open)
    }

    @Test fun anOpenSessionSurvivesBeingRebuiltFromStorage() {
        val first = SessionTracker()
        first.feed(ev("a", UsageKind.RESUMED, 1000))
        val second = SessionTracker(first.open)
        assertEquals(listOf(UsageSession("a", 1000, 2000)), second.feed(ev("a", UsageKind.SCREEN_OFF, 2000)))
    }
}
