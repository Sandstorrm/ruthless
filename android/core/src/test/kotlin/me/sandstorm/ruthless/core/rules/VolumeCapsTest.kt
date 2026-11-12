package me.sandstorm.ruthless.core.rules

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeCapsTest {
    private fun cap(max: Int, headphones: Int? = null, id: String = "volume", enabled: Boolean? = null) =
        Rule(id, "volume_cap", buildJsonObject { put("maxPercent", max); if (headphones != null) put("headphoneMaxPercent", headphones) }, enabled)

    @Test fun `no rule means no cap`() {
        assertNull(VolumeCaps.resolve(emptyList()))
        assertNull(VolumeCaps.resolve(listOf(Rule("x", "daily_limit", buildJsonObject { put("app", "a"); put("minutes", 5) }))))
    }

    @Test fun `reads one rule`() {
        assertEquals(VolumeCap(60, 40), VolumeCaps.resolve(listOf(cap(60, 40))))
        assertEquals(VolumeCap(60, null), VolumeCaps.resolve(listOf(cap(60))))
    }

    @Test fun `a disabled rule is ignored`() {
        assertNull(VolumeCaps.resolve(listOf(cap(60, enabled = false))))
    }

    @Test fun `the smallest value of each field wins`() {
        assertEquals(VolumeCap(40, 20), VolumeCaps.resolve(listOf(cap(60, 30), cap(40, 20, id = "other"))))
        assertEquals(VolumeCap(40, 30), VolumeCaps.resolve(listOf(cap(60, 30), cap(40, id = "other"))))
    }

    @Test fun `a rule that cannot be read is ignored`() {
        val broken = Rule("v", "volume_cap", buildJsonObject { put("maxPercent", "loud") })
        assertEquals(VolumeCap(50, null), VolumeCaps.resolve(listOf(broken, cap(50, id = "ok"))))
    }

    @Test fun `percents are kept inside 0 to 100`() {
        assertEquals(VolumeCap(100, 0), VolumeCaps.resolve(listOf(cap(150, -5))))
    }

    @Test fun `headphones use their own cap but never go above the normal one`() {
        assertEquals(60, VolumeCaps.percentFor(VolumeCap(60, 40), headphones = false))
        assertEquals(40, VolumeCaps.percentFor(VolumeCap(60, 40), headphones = true))
        assertEquals(60, VolumeCaps.percentFor(VolumeCap(60, 90), headphones = true))
        assertEquals(60, VolumeCaps.percentFor(VolumeCap(60, null), headphones = true))
    }

    @Test fun `the index rounds to the nearest step`() {
        assertEquals(8, VolumeCaps.maxIndex(50, 0, 15)) // 7.5 rounds up
        assertEquals(7, VolumeCaps.maxIndex(47, 0, 15)) // 7.05
        assertEquals(15, VolumeCaps.maxIndex(100, 0, 15))
        assertEquals(0, VolumeCaps.maxIndex(0, 0, 15))
        assertEquals(0, VolumeCaps.maxIndex(3, 0, 15)) // 0.45
        assertEquals(1, VolumeCaps.maxIndex(4, 0, 15)) // 0.6
    }

    @Test fun `a stream with a minimum above zero counts from it`() {
        assertEquals(1, VolumeCaps.maxIndex(0, 1, 7))
        assertEquals(4, VolumeCaps.maxIndex(50, 1, 7))
        assertEquals(7, VolumeCaps.maxIndex(100, 1, 7))
    }
}
