package me.sandstorm.ruthless.core.rules

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import me.sandstorm.ruthless.core.api.GuardJson

/**
 * The anchor the clock counts from: at [elapsedMs] (`elapsedRealtime`) in boot [boot] the time was [trustedMs].
 * [latestMs] is the newest time handed out, kept so a reboot with no server contact never goes back in time.
 */
@Serializable
data class ClockState(val trustedMs: Long, val elapsedMs: Long, val boot: Int, val latestMs: Long)

/**
 * Time that an offline clock change cannot fool (spec: Features > Clock trust, schema/RULES.md). Within a boot it is the
 * last server time plus the time since boot, so the wall clock is not read at all. A boot with no anchor takes the wall
 * clock, but never earlier than the latest time seen before. [anchor] is called with the server's time on every answer.
 * No Android types: the caller passes the three clocks in.
 */
class TrustedClock(private val load: () -> String?, private val save: (String) -> Unit) {
    private fun read(): ClockState? = try {
        load()?.let { GuardJson.decodeFromString<ClockState>(it) }
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun write(s: ClockState) = save(GuardJson.encodeToString(s))

    @Synchronized fun now(wallMs: Long, elapsedMs: Long, boot: Int): Long {
        val s = read()
        if (s != null && s.boot == boot && elapsedMs >= s.elapsedMs) {
            val t = s.trustedMs + (elapsedMs - s.elapsedMs)
            // Remember how far we got now and then, so a reboot starts from here at the earliest.
            if (t - s.latestMs >= LATEST_SAVE_MS) write(s.copy(latestMs = t))
            return t
        }
        val t = maxOf(wallMs, s?.latestMs ?: 0L)
        write(ClockState(t, elapsedMs, boot, t))
        return t
    }

    /** The server said it is [serverMs] right now. */
    @Synchronized fun anchor(serverMs: Long, elapsedMs: Long, boot: Int) = write(ClockState(serverMs, elapsedMs, boot, serverMs))

    companion object {
        const val LATEST_SAVE_MS = 60_000L
    }
}
