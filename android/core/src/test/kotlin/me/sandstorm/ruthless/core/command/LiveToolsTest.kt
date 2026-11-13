package me.sandstorm.ruthless.core.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class LiveToolsTest {
    private fun seconds(n: Any?) = JsonObject(mapOf("seconds" to if (n is Int) JsonPrimitive(n) else JsonPrimitive(n as String?)))

    @Test fun findItDefaultsToTwentySeconds() {
        assertEquals(20, LiveTools.findItSeconds(null))
        assertEquals(20, LiveTools.findItSeconds(JsonObject(emptyMap())))
    }

    @Test fun findItTakesZeroToStopAndUpToTheLimit() {
        assertEquals(0, LiveTools.findItSeconds(seconds(0)))
        assertEquals(120, LiveTools.findItSeconds(seconds(120)))
    }

    @Test fun findItRefusesWhatItDoesNotUnderstand() {
        assertNull(LiveTools.findItSeconds(seconds(121)))
        assertNull(LiveTools.findItSeconds(seconds(-1)))
        assertNull(LiveTools.findItSeconds(seconds("soon")))
    }

    @Test fun currentAppDetailIsJson() {
        assertEquals("""{"app":"com.x","label":"X","screenOn":true}""", LiveTools.currentAppDetail("com.x", "X", true))
        assertEquals("""{"app":null,"screenOn":false}""", LiveTools.currentAppDetail(null, null, false))
    }

    @Test fun foregroundIsTheLastAppToResumeThatHasNotPaused() {
        assertNull(LiveTools.foreground(emptyList()))
        assertEquals("b", LiveTools.foreground(listOf("a" to true, "a" to false, "b" to true)))
        assertEquals("b", LiveTools.foreground(listOf("a" to true, "b" to true, "a" to false))) // a pauses after b came up
        assertNull(LiveTools.foreground(listOf("a" to true, "a" to false)))
    }
}
