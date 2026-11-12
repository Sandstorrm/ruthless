package me.sandstorm.ruthless.guard

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import me.sandstorm.ruthless.core.model.PinHash

/** Wrong PINs in a row before each lockout. */
const val PIN_TRIES_PER_ROUND = 5
const val PIN_LOCK_BASE_MS = 60_000L
const val PIN_LOCK_MAX_MS = 30 * 60_000L

/** How long the "Block installs" override lasts. */
const val INSTALLS_OVERRIDE_MS = 5 * 60_000L

/** Checks [pin] against the hash the server sent, with the same PBKDF2 parameters as `server/src/lib/pin.ts`. */
fun verifyPin(pin: String, expected: PinHash): Boolean {
    val spec = PBEKeySpec(pin.toCharArray(), Base64.getDecoder().decode(expected.salt), expected.iterations, 256)
    val actual = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
    return MessageDigest.isEqual(actual, Base64.getDecoder().decode(expected.hash))
}

/**
 * What survives between PIN screens. [failures] counts wrong PINs since the last right one. A lock runs for
 * [lockMs] from [lockStart] (`elapsedRealtime`) in boot number [lockBoot]. A restart does not clear it: the lock
 * starts again in full, because `elapsedRealtime` has no meaning across boots.
 */
data class PinLockState(val failures: Int = 0, val lockMs: Long = 0, val lockStart: Long = 0, val lockBoot: Int = -1)

/** The lock a wrong PIN earns once there have been [failures] of them in a row: none, except on every fifth. 1 minute, doubling, up to 30. */
fun lockAfter(failures: Int): Long {
    if (failures <= 0 || failures % PIN_TRIES_PER_ROUND != 0) return 0
    val round = failures / PIN_TRIES_PER_ROUND
    return minOf(PIN_LOCK_MAX_MS, PIN_LOCK_BASE_MS shl (round - 1).coerceAtMost(10))
}

sealed interface PinResult {
    data object Correct : PinResult
    /** [triesLeft] wrong PINs remain in this round; [lockedMs] is set when this one started a lockout. */
    data class Wrong(val triesLeft: Int, val lockedMs: Long) : PinResult
    data class Locked(val remainingMs: Long) : PinResult
}

/** The lockout rules. [now] is `elapsedRealtime` and [boot] the boot count, passed in so this runs in unit tests. */
class PinGate(private val load: () -> PinLockState, private val save: (PinLockState) -> Unit) {
    /** Milliseconds of lockout left, 0 when the PIN may be tried. */
    fun remainingMs(now: Long, boot: Int): Long {
        val s = load()
        if (s.lockMs <= 0) return 0
        if (s.lockBoot != boot) {
            save(s.copy(lockStart = now, lockBoot = boot)) // Restarted: start the lock over from here.
            return s.lockMs
        }
        return (s.lockStart + s.lockMs - now).coerceIn(0, s.lockMs)
    }

    fun attempt(pin: String, expected: PinHash, now: Long, boot: Int): PinResult {
        val locked = remainingMs(now, boot)
        if (locked > 0) return PinResult.Locked(locked)
        if (verifyPin(pin, expected)) {
            save(PinLockState())
            return PinResult.Correct
        }
        val failures = load().failures + 1
        val lock = lockAfter(failures)
        save(PinLockState(failures, lock, now, boot))
        return PinResult.Wrong(PIN_TRIES_PER_ROUND - failures % PIN_TRIES_PER_ROUND, lock)
    }
}

/** True while a "Block installs" override that ends at [until] (`elapsedRealtime`), granted in boot [grantedBoot], is still running. */
fun overrideActive(until: Long, grantedBoot: Int, now: Long, boot: Int): Boolean = until > 0 && grantedBoot == boot && now < until
