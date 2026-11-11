package me.sandstorm.ruthless.guard

/** The few usage events the tracker cares about, already mapped from Android's `UsageEvents`. */
/**
 * Android also reports ACTIVITY_STOPPED, but it arrives after the next screen has resumed, so it would end a session
 * that is still going. PAUSED always comes first, so STOPPED is not needed.
 */
enum class UsageKind { RESUMED, PAUSED, SCREEN_OFF, SHUTDOWN }

data class UsageEvent(val pkg: String, val kind: UsageKind, val time: Long)

/** An app that was in the foreground from [start] to [end], epoch ms. */
data class UsageSession(val pkg: String, val start: Long, val end: Long) {
    val durationMs: Long get() = end - start
}

/** The app in the foreground right now. [pausedAt] is set once its activity paused and nothing took over yet. */
data class OpenSession(val pkg: String, val start: Long, val pausedAt: Long? = null)

/** Turns Android's foreground events into whole sessions. No Android types, so it is unit tested. */
class SessionTracker(var open: OpenSession? = null) {
    /** Feed events in time order. Returns the sessions they closed. */
    fun feed(e: UsageEvent): List<UsageSession> {
        val cur = open
        return when (e.kind) {
            UsageKind.RESUMED -> when {
                cur == null -> { open = OpenSession(e.pkg, e.time); emptyList() }
                cur.pkg == e.pkg -> { open = cur.copy(pausedAt = null); emptyList() } // Another screen of the same app.
                else -> { open = OpenSession(e.pkg, e.time); listOfNotNull(close(cur, e.time)) }
            }
            // The app may be back a moment later (a new screen), so wait before closing it.
            UsageKind.PAUSED -> {
                if (cur != null && cur.pkg == e.pkg && cur.pausedAt == null) open = cur.copy(pausedAt = e.time)
                emptyList()
            }
            UsageKind.SCREEN_OFF, UsageKind.SHUTDOWN -> {
                open = null
                listOfNotNull(cur?.let { close(it, e.time) })
            }
        }
    }

    /** Closes a paused session nobody took over from. Call after feeding a batch of events. */
    fun settle(now: Long, graceMs: Long = GRACE_MS): List<UsageSession> {
        val cur = open ?: return emptyList()
        val paused = cur.pausedAt ?: return emptyList()
        if (now - paused < graceMs) return emptyList()
        open = null
        return listOfNotNull(close(cur, paused))
    }

    private fun close(s: OpenSession, at: Long): UsageSession? = UsageSession(s.pkg, s.start, s.pausedAt ?: at).takeIf { it.end >= it.start }

    companion object {
        const val GRACE_MS = 3_000L
    }
}
