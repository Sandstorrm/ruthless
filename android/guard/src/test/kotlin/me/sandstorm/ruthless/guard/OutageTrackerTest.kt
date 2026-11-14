package me.sandstorm.ruthless.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutageTrackerTest {
    private var clock = 0L
    private val tracker = OutageTracker { clock }

    @Test
    fun onlyTheFirstFailedTryOfAStretchIsWorthWritingDown() {
        assertTrue(tracker.failed())
        assertFalse(tracker.failed())
        assertFalse(tracker.failed())
    }

    @Test
    fun theConnectionThatEndsAStretchSaysHowManyTriesAndHowLong() {
        clock = 1_000
        tracker.failed()
        clock = 31_000
        tracker.failed()
        clock = 91_000
        assertEquals(2 to 90_000L, tracker.opened())
        // And the next stretch starts from nothing.
        assertEquals(0 to null, tracker.opened())
        assertTrue(tracker.failed())
    }

    @Test
    fun aConnectionThatDroppedIsDownFromThenEvenBeforeAnyTryFails() {
        clock = 5_000
        tracker.dropped()
        clock = 8_000
        tracker.dropped() // A second drop does not move the start.
        clock = 65_000
        assertEquals(0 to 60_000L, tracker.opened())
    }
}
