package me.sandstorm.ruthless.guard

import android.content.Context
import java.time.ZoneId
import me.sandstorm.ruthless.core.model.GrantState
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.rules.GrantWindows
import me.sandstorm.ruthless.core.rules.Grants
import me.sandstorm.ruthless.core.rules.Penalties
import me.sandstorm.ruthless.core.rules.RuleContext
import me.sandstorm.ruthless.core.rules.RuleEngine
import me.sandstorm.ruthless.core.rules.Segment

/** Foreground usage the collectors just read: sessions that closed, the one still open, and the wall clock at the time. */
data class UsageSnapshot(val sessions: List<UsageSession>, val open: OpenSession?, val wallNow: Long)

/** What the Guard tells the server about today: the day, usage that counts towards limits, usage under a grant, and running grants. */
data class TimersSnapshot(val day: String, val usageMs: Map<String, Long>, val grantedMs: Map<String, Long>, val grants: List<GrantState>)

/**
 * The rule engine on the tablet: keeps the day's usage and the timed grants, and turns them into what the Enforcer
 * needs. The decisions are in core ([RuleEngine], [Grants]); this holds the state and the Android clock.
 */
class RuleRuntime(private val context: Context, private val store: GuardStore = GuardStore(context)) {
    @Volatile private var foreground: String? = null

    private fun policy(): EffectivePolicy? = store.loadBundle()?.let { mergePolicy(it.shared, it.user) }
    /** Whether time used under a timed grant counts towards daily limits (a setting in the panel, on by default). */
    private fun grantsCount(): Boolean = store.loadBundle()?.grantsCountTowardsLimits ?: true
    private fun zone(): ZoneId = ZoneId.systemDefault()
    private fun now() = GuardClock.now(context)

    /** Adds what the collectors read to today's count. Safe to call more than once for the same sessions. */
    @Synchronized fun count(snapshot: UsageSnapshot) {
        val reset = policy()?.dailyResetTime ?: DEFAULT_RESET
        val now = now()
        // Event times are wall clock. Move them onto the trusted clock by how far off it is right now.
        val shift = now - snapshot.wallNow
        val segments = snapshot.sessions.map { Segment(it.pkg, it.start + shift, it.end + shift) }.toMutableList()
        val open = snapshot.open
        if (open != null) segments += Segment(open.pkg, open.start + shift, (open.pausedAt ?: snapshot.wallNow) + shift)
        val usage = store.usage.rolled(now, zone(), reset).add(segments, zone(), reset, store.grantWindows)
        store.usage = usage
        store.grantWindows = GrantWindows.pruned(store.grantWindows, usage.countedUntil)
        foreground = open?.takeIf { it.pausedAt == null }?.pkg
    }

    /** What the rules say now, with the next time to look again. Null until a policy has arrived. */
    @Synchronized fun view(): RuleView? {
        val policy = policy() ?: return null
        val now = now()
        val usage = store.usage.rolled(now, zone(), policy.dailyResetTime)
        val others = store.othersUsage?.takeIf { it.day == usage.day }?.othersMs ?: emptyMap()
        val penalty = Penalties.forDay(store.loadBundle()?.penalties, usage.day)
        val verdict = RuleEngine.evaluate(RuleContext(policy, now, zone(), usage.countable(grantsCount()), others, foreground, penalty.subtractMs, penalty.restrictedDay))
        val grants = Grants.running(store.grants, now)
        val next = (listOfNotNull(verdict.nextChangeAt) + grants.map { it.endsAt }).min()
        return RuleView(verdict, grants.mapTo(HashSet()) { it.app }, next, now)
    }

    /** Today's usage and the grants still running, for the report to the server. */
    @Synchronized fun report(): TimersSnapshot {
        val now = now()
        val usage = store.usage.rolled(now, zone(), policy()?.dailyResetTime ?: DEFAULT_RESET)
        // What the server gets for usage is what counts towards limits, so devices share the same view of it.
        return TimersSnapshot(usage.day, usage.countable(grantsCount()), usage.underGrant, Grants.running(store.grants, now))
    }

    @Synchronized fun startGrant(app: String, minutes: Int): GrantState {
        val now = now()
        val grants = Grants.start(store.grants, app, minutes, now)
        store.grants = grants
        val granted = grants.first { it.app == app }
        store.grantWindows = GrantWindows.opened(store.grantWindows, app, now, granted.endsAt)
        return granted
    }

    /** Null when no grant for [app] is running. */
    @Synchronized fun extendGrant(app: String, minutes: Int): GrantState? {
        val now = now()
        val grants = Grants.extend(store.grants, app, minutes, now) ?: return null
        store.grants = grants
        val granted = grants.first { it.app == app }
        store.grantWindows = GrantWindows.extended(store.grantWindows, app, now, granted.endsAt)
        return granted
    }

    /** True when a grant was running. */
    @Synchronized fun revokeGrant(app: String): Boolean {
        val now = now()
        val before = Grants.running(store.grants, now)
        store.grants = Grants.revoke(before, app, now)
        store.grantWindows = GrantWindows.revoked(store.grantWindows, app, now)
        return before.any { it.app == app }
    }

    companion object {
        const val DEFAULT_RESET = "04:00"
    }
}
