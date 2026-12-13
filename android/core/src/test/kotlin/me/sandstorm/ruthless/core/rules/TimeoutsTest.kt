package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.Timeout
import me.sandstorm.ruthless.core.model.TimeoutSettings
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.mergePolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeoutsTest {
    private val timed = Timeout("a", startsAt = 1_000, endsAt = 5_000)
    private val open = Timeout("b", startsAt = 1_000)

    @Test fun `warns, locks, then is over by itself`() {
        assertEquals(TimeoutPhase.Warning("a", 1_000, 5_000), timeoutPhase(timed, null, 999))
        assertEquals(TimeoutPhase.Locked("a", 5_000), timeoutPhase(timed, null, 1_000))
        assertEquals(TimeoutPhase.Off, timeoutPhase(timed, null, 5_000))
        assertEquals(1_000L, timeoutPhase(timed, null, 0).nextChangeAt)
        assertEquals(5_000L, timeoutPhase(timed, null, 2_000).nextChangeAt)
    }

    @Test fun `without an end it stays`() {
        assertEquals(TimeoutPhase.Locked("b", null), timeoutPhase(open, null, Long.MAX_VALUE))
        assertEquals(null, timeoutPhase(open, null, 2_000).nextChangeAt)
    }

    @Test fun `the PIN ends the one it was entered for, not the next`() {
        assertEquals(TimeoutPhase.Off, timeoutPhase(open, "b", 2_000))
        assertEquals(TimeoutPhase.Locked("a", 5_000), timeoutPhase(timed, "b", 2_000))
        assertEquals(TimeoutPhase.Off, timeoutPhase(null, null, 2_000))
    }

    @Test fun `what it does is merged field by field`() {
        val shared = SharedPolicy(version = 1, timeout = TimeoutSettings(allow = TimeoutSettings.Allow.PHONE, message = "Bed", warnMinutes = 5))
        val user = UserPolicy(version = 1, timeout = TimeoutSettings(warnMinutes = 0))
        val merged = mergePolicy(shared, user).timeout
        assertEquals(TimeoutSettings.Allow.PHONE, merged.allow)
        assertEquals("Bed", merged.message)
        assertEquals(0, merged.warnMinutes)
        assertEquals(TimeoutSettings.Allow.NONE, mergePolicy(SharedPolicy(version = 1), UserPolicy(version = 1)).timeout.allow)
    }
}
