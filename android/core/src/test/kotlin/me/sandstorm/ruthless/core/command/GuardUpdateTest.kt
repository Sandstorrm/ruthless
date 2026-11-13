package me.sandstorm.ruthless.core.command

import me.sandstorm.ruthless.core.model.UpdateGuardParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GuardUpdateTest {
    private val sha = "a".repeat(64)
    private val params = UpdateGuardParams(version = 35, sha256 = sha, bytes = 1000)

    @Test fun `takes a newer version`() {
        assertNull(GuardUpdate.refusal(34, params))
    }

    @Test fun `turns down the same or an older version`() {
        assertNotNull(GuardUpdate.refusal(35, params))
        assertNotNull(GuardUpdate.refusal(36, params))
    }

    @Test fun `accepts the file the server promised`() {
        assertNull(GuardUpdate.mismatch(params, 1000, sha))
        assertNull(GuardUpdate.mismatch(params, 1000, sha.uppercase()))
    }

    @Test fun `refuses a wrong size or a wrong checksum`() {
        assertEquals("The download is 999 bytes, not the 1000 the server promised.", GuardUpdate.mismatch(params, 999, sha))
        assertNotNull(GuardUpdate.mismatch(params, 1000, "b".repeat(64)))
    }
}
