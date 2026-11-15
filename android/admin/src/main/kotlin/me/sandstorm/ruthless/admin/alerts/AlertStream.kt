package me.sandstorm.ruthless.admin.alerts

/** One server-sent event. [event] is "message" when the Server sent no `event:` line. */
data class SseEvent(val id: String?, val event: String, val data: String)

/**
 * Reads a server-sent event stream a line at a time (the format the Server's `alerts-stream.ts` writes). Feed every line,
 * without its line break, to [line]: it returns the event a blank line completes, else null. Comment lines (`: keepalive`)
 * and `retry:` are ignored, several `data:` lines join with a newline, and an event with no data is dropped, as the
 * EventSource standard says.
 */
class SseParser {
    private var id: String? = null
    private var event: String? = null
    private val data = StringBuilder()
    private var hasData = false

    fun line(raw: String): SseEvent? {
        if (raw.isEmpty()) {
            val out = if (hasData) SseEvent(id, event ?: "message", data.toString()) else null
            event = null
            data.setLength(0)
            hasData = false
            return out
        }
        if (raw.startsWith(":")) return null
        val colon = raw.indexOf(':')
        val field = if (colon < 0) raw else raw.substring(0, colon)
        var value = if (colon < 0) "" else raw.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "id" -> if ('\u0000' !in value) id = value
            "event" -> event = value
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
        }
        return null
    }
}

/** What to send and keep so the stream picks up where it left off, and so history is not announced as news. Pure; the service stores the numbers. */
object AlertResume {
    /** The `Last-Event-ID` to send, none before the first alert was seen. */
    fun lastEventId(stored: Long): String? = if (stored > 0) stored.toString() else null

    /** Replays and live alerts both arrive on the stream; one at or below what was seen is a repeat. */
    fun isNew(stored: Long, id: Long): Boolean = id > stored

    /**
     * What to keep after the Server's `hello` (`latestId` is its newest alert). With nothing stored yet, "now" is the newest
     * alert, so the alerts from before the app was set up are not announced. If the Server's newest is below what was stored
     * (a database that was reset), the stored number would hide every new alert, so it follows the Server down.
     */
    fun afterHello(stored: Long, latestId: Long): Long = if (stored == 0L || latestId < stored) latestId else stored
}

/** Waits between tries to reach the Server: 2 s, doubling to a minute. The service resets it once a connection works. */
class Backoff(private val baseMs: Long = 2_000, private val maxMs: Long = 60_000) {
    private var tries = 0

    /** The wait before the next try, without jitter. */
    fun next(): Long {
        val shift = minOf(tries, 20)
        tries++
        return minOf(maxMs, baseMs shl shift)
    }

    fun reset() {
        tries = 0
    }

    companion object {
        /** Spreads [ms] over its upper half so several apps do not come back in step. [random] is in 0 until 1. */
        fun jittered(ms: Long, random: Double): Long = (ms / 2 + ms / 2 * random).toLong()
    }
}
