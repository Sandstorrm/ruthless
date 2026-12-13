package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.TimeoutSettings.Allow
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeoutLockTest {
    private val always = listOf("app.clock", "app.phone")

    @Test fun `the screen offers what the policy leaves usable`() {
        assertEquals(emptyList<String>(), timeoutApps(Allow.NONE, "app.phone", always))
        assertEquals(emptyList<String>(), timeoutApps(Allow.EMERGENCY, "app.phone", always))
        assertEquals(listOf("app.phone"), timeoutApps(Allow.PHONE, "app.phone", always))
        assertEquals(listOf("app.phone", "app.clock"), timeoutApps(Allow.ALWAYS, "app.phone", always))
        assertEquals(emptyList<String>(), timeoutApps(Allow.PHONE, null, always))
    }

    @Test fun `a call can always be answered, offered or not`() {
        assertEquals(setOf("guard", "call.screen"), timeoutPackages("guard", emptyList(), listOf("call.screen")))
        assertEquals(setOf("guard", "app.clock", "call.screen"), timeoutPackages("guard", listOf("app.clock"), listOf("call.screen")))
    }
}
