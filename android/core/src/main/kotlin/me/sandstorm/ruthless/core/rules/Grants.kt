package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.GrantState

/** Timed grants (spec: Features > Timers). Plain functions on the list the Guard keeps, so they are unit tested. */
object Grants {
    private const val MINUTE_MS = 60_000L

    /** Grants still running at [now]. */
    fun running(grants: List<GrantState>, now: Long): List<GrantState> = grants.filter { it.endsAt > now }

    /** [app] is accessible for [minutes] from [now]; a grant that is already running is replaced. */
    fun start(grants: List<GrantState>, app: String, minutes: Int, now: Long): List<GrantState> =
        running(grants, now).filter { it.app != app } + GrantState(app, now + minutes * MINUTE_MS)

    /** Adds [minutes] to a running grant. Null when there is none to extend. */
    fun extend(grants: List<GrantState>, app: String, minutes: Int, now: Long): List<GrantState>? {
        val live = running(grants, now)
        val g = live.firstOrNull { it.app == app } ?: return null
        return live.filter { it.app != app } + g.copy(endsAt = g.endsAt + minutes * MINUTE_MS)
    }

    /** Ends the grant for [app]. */
    fun revoke(grants: List<GrantState>, app: String, now: Long): List<GrantState> = running(grants, now).filter { it.app != app }
}
