package me.sandstorm.ruthless.guard

import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import me.sandstorm.ruthless.core.model.PinHash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinGateTest {
    private fun hashOf(pin: String): PinHash {
        val salt = ByteArray(16) { it.toByte() }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 1000, 256)).encoded
        return PinHash(PinHash.Algorithm.PBKDF2_MINUS_SHA256, 1000, Base64.getEncoder().encodeToString(salt), Base64.getEncoder().encodeToString(key))
    }

    private val hash = hashOf("2468")

    private class Mem { var state = PinLockState() }

    private fun gate(m: Mem) = PinGate({ m.state }, { m.state = it })

    @Test fun rightPinPasses() = assertTrue(verifyPin("2468", hash))

    @Test fun wrongPinFails() = assertFalse(verifyPin("2469", hash))

    @Test fun locksStartOnEveryFifthMissAndDouble() {
        assertEquals(0, lockAfter(4))
        assertEquals(60_000, lockAfter(5))
        assertEquals(0, lockAfter(7))
        assertEquals(120_000, lockAfter(10))
        assertEquals(240_000, lockAfter(15))
        assertEquals(PIN_LOCK_MAX_MS, lockAfter(500))
    }

    @Test fun fifthWrongPinLocksAndTheLockRuns() {
        val g = gate(Mem())
        repeat(4) { i -> assertEquals(PinResult.Wrong(4 - i, 0), g.attempt("0000", hash, 0, 1)) }
        assertEquals(PinResult.Wrong(5, 60_000), g.attempt("0000", hash, 0, 1))
        assertEquals(PinResult.Locked(60_000), g.attempt("2468", hash, 0, 1)) // Even the right PIN waits.
        assertEquals(30_000, g.remainingMs(30_000, 1))
        assertEquals(0, g.remainingMs(60_000, 1))
        assertEquals(PinResult.Correct, g.attempt("2468", hash, 60_000, 1))
    }

    @Test fun rightPinResetsTheCount() {
        val m = Mem()
        val g = gate(m)
        repeat(3) { g.attempt("0000", hash, 0, 1) }
        g.attempt("2468", hash, 0, 1)
        assertEquals(PinLockState(), m.state)
    }

    @Test fun laterRoundsLockLonger() {
        val g = gate(Mem())
        repeat(5) { g.attempt("0000", hash, 0, 1) }
        repeat(4) { g.attempt("0000", hash, 60_000, 1) }
        assertEquals(PinResult.Wrong(5, 120_000), g.attempt("0000", hash, 60_000, 1))
    }

    @Test fun aRestartDoesNotClearALockButRestartsIt() {
        val m = Mem()
        val g = gate(m)
        repeat(5) { g.attempt("0000", hash, 100, 1) }
        assertEquals(60_000, g.remainingMs(50, 2)) // New boot: elapsedRealtime started over.
        assertEquals(10_000, g.remainingMs(50_050, 2))
        assertEquals(5, m.state.failures)
    }

    @Test fun overrideEndsOnTimeAndOnRestart() {
        assertTrue(overrideActive(300_000, 1, 1_000, 1))
        assertFalse(overrideActive(300_000, 1, 300_000, 1))
        assertFalse(overrideActive(300_000, 1, 1_000, 2))
        assertFalse(overrideActive(0, -1, 1_000, -1))
    }
}
