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
}
