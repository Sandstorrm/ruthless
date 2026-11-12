package me.sandstorm.ruthless.core.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class TrustedClockTest {
    private var saved: String? = null
    private val clock = TrustedClock({ saved }, { saved = it })

    @Test fun `the first reading takes the wall clock`() {
        assertEquals(1_000_000L, clock.now(wallMs = 1_000_000, elapsedMs = 500, boot = 7))
    }

    @Test fun `within a boot the wall clock is not read`() {
        clock.anchor(serverMs = 5_000_000, elapsedMs = 1_000, boot = 7)
        // The wall clock was set a day ahead; the trusted time only moves with uptime.
        assertEquals(5_002_000L, clock.now(wallMs = 90_000_000, elapsedMs = 3_000, boot = 7))
        // And set back.
        assertEquals(5_009_000L, clock.now(wallMs = 1, elapsedMs = 10_000, boot = 7))
    }

    @Test fun `a new server time re-anchors even backwards`() {
        clock.anchor(5_000_000, 1_000, 7)
        clock.now(0, 400_000, 7)
        clock.anchor(5_100_000, 400_000, 7)
        assertEquals(5_100_500L, clock.now(0, 400_500, 7))
    }

    @Test fun `a reboot never goes back before the latest time seen`() {
        clock.anchor(5_000_000, 1_000, 7)
        clock.now(0, 301_000, 7) // 5_300_000, saved as the latest.
        // New boot with the wall clock set well back: take the latest instead.
        assertEquals(5_300_000L, clock.now(wallMs = 1_000_000, elapsedMs = 20_000, boot = 8))
        // The wall clock caught up and passed it.
        assertEquals(6_000_000L, clock.now(wallMs = 6_000_000, elapsedMs = 20_000, boot = 9))
    }

    @Test fun `a new boot counts on from its first reading`() {
        clock.anchor(5_000_000, 1_000, 7)
        clock.now(0, 2_000, 7)
        val first = clock.now(wallMs = 5_100_000, elapsedMs = 10_000, boot = 8)
        assertEquals(first + 5_000, clock.now(wallMs = 0, elapsedMs = 15_000, boot = 8))
    }

    @Test fun `unreadable state starts over`() {
        saved = "not json"
        assertEquals(42L, clock.now(42, 1, 1))
    }
}
