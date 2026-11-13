package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.Penalty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PenaltiesTest {
    private fun subtract(day: String, minutes: Int, id: String = "s$day$minutes") = Penalty(id, day, Penalty.Type.SUBTRACT_TIME, minutes)
    private fun restricted(day: String, id: String = "r$day") = Penalty(id, day, Penalty.Type.RESTRICTED_DAY)

    @Test fun `no penalties means nothing is taken off`() {
        assertEquals(DayPenalty(), Penalties.forDay(null, "2026-11-12"))
        assertEquals(DayPenalty(), Penalties.forDay(emptyList(), "2026-11-12"))
    }

    @Test fun `only penalties for the current day count`() {
        val list = listOf(subtract("2026-11-11", 30), subtract("2026-11-12", 20), restricted("2026-11-13"))
        val p = Penalties.forDay(list, "2026-11-12")
        assertEquals(20 * 60_000L, p.subtractMs)
        assertFalse(p.restrictedDay)
    }

    @Test fun `subtract amounts add up`() {
        assertEquals(45 * 60_000L, Penalties.forDay(listOf(subtract("2026-11-12", 30), subtract("2026-11-12", 15)), "2026-11-12").subtractMs)
    }

    @Test fun `a restricted day is enough`() {
        assertTrue(Penalties.forDay(listOf(restricted("2026-11-12"), restricted("2026-11-12", "again")), "2026-11-12").restrictedDay)
    }

    @Test fun `a subtract penalty without minutes takes nothing off`() {
        assertEquals(0L, Penalties.forDay(listOf(Penalty("x", "2026-11-12", Penalty.Type.SUBTRACT_TIME)), "2026-11-12").subtractMs)
    }
}
