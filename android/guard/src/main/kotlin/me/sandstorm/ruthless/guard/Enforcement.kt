package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.isManageable
import me.sandstorm.ruthless.core.rules.RuleVerdict

/** The Play Store. An ordinary app in the lists, except that it can be unhidden while the tablet is docked with the screen off (schema/RULES.md, "Play Store"). */
const val PLAY_STORE = "com.android.vending"

/** Whether Block installs is lifted: only while the tablet is [docked] and the screen is off, the same window the Play Store updates in. */
fun installsLifted(docked: Boolean, screenOn: Boolean): Boolean = docked && !screenOn

/**
 * Whether the Play Store is let through the app lists: `playStoreWhileDocked` is on and the tablet is [docked] with the screen off.
 * It can then update apps in the background overnight, but nobody can open it while the screen is on.
 */
fun playStoreUnhidden(policy: EffectivePolicy, docked: Boolean, screenOn: Boolean): Boolean = policy.playStoreWhileDocked && docked && !screenOn

/** An installed app as the Enforcer sees it. No Android types, so the decision below is unit testable. */
data class Candidate(val packageName: String, val hasLauncherIcon: Boolean, val isSystem: Boolean, val label: String = packageName, val installedAt: Long? = null)

/** What an app should look like on the tablet. */
enum class Desired {
    /** Visible and launchable. */
    ALLOWED,
    /** Blocked and hidden from the launcher (`blockedBehaviour: hidden`). */
    HIDDEN,
    /** Blocked, shown greyed out (`blockedBehaviour: greyed`). */
    SUSPENDED,
}

/** What the rules say right now: the engine's [verdict], the apps with a running grant, and when to look again ([nextChangeAt], trusted ms). */
data class RuleView(val verdict: RuleVerdict, val granted: Set<String>, val nextChangeAt: Long, val now: Long) {
    /** Changes exactly when the desired state of some app can change, so the Enforcer is only run then. */
    val signature: Any get() = Triple(verdict.blocked, verdict.restrictedDay, granted)
}

/**
 * Decides the desired state of every manageable app (schema/MERGE.md, "App access"; schema/RULES.md, "Precedence").
 * Apps in [protected] are never touched: the Guard itself and anything the tablet needs to stay usable.
 * A running grant makes an app [Desired.ALLOWED] whatever else blocks it. An app the policy blocks stays blocked, even
 * if always-on. A limit, schedule or restricted day suspends the app (greyed, whatever `blockedBehaviour` says).
 * The Play Store follows the app lists like any other app, except that [playStoreUnhidden] lets it past them (the rules
 * still apply).
 */
fun desiredStates(policy: EffectivePolicy, candidates: Collection<Candidate>, protected: Set<String>, rules: RuleView? = null, docked: Boolean = false, screenOn: Boolean = false): Map<String, Desired> {
    val blocked = when (policy.blockedBehaviour) {
        SharedPolicy.BlockedBehaviour.HIDDEN -> Desired.HIDDEN
        SharedPolicy.BlockedBehaviour.GREYED -> Desired.SUSPENDED
    }
    val result = HashMap<String, Desired>()
    for (c in candidates) {
        if (c.packageName in protected) continue
        if (!isManageable(policy, c.hasLauncherIcon, c.isSystem)) continue
        result[c.packageName] = when {
            rules != null && c.packageName in rules.granted -> Desired.ALLOWED
            // Docked with the screen off, the Play Store is let past the app lists so it can update apps overnight.
            (c.packageName != PLAY_STORE || !playStoreUnhidden(policy, docked, screenOn)) && appAccess(policy, c.packageName) == AppAccess.BLOCKED -> blocked
            rules?.verdict?.reasonFor(c.packageName) != null -> Desired.SUSPENDED
            else -> Desired.ALLOWED
        }
    }
    return result
}

/**
 * Why [pkg] is blocked, for the log: `policy` (the app lists), or what the rules say (`daily_limit`, `schedule`,
 * `restricted_day`). Only meaningful for an app [desiredStates] does not allow, and follows its order of precedence.
 */
fun blockReasonOf(policy: EffectivePolicy, pkg: String, rules: RuleView?, docked: Boolean = false, screenOn: Boolean = false): String = when {
    (pkg != PLAY_STORE || !playStoreUnhidden(policy, docked, screenOn)) && appAccess(policy, pkg) == AppAccess.BLOCKED -> "policy"
    else -> rules?.verdict?.reasonFor(pkg)?.name?.lowercase() ?: "policy"
}

/**
 * Whether an app that came to the front at [openedAt] counts as a blocked app showing up, when the block was last
 * (re)applied at [enforcedAt] (both wall clock ms). An app that opened before the block took hold, or while it was
 * still being applied ([graceMs]), is not a sign of anything: the next enforcement closes it.
 */
fun openedAfterBlock(openedAt: Long, enforcedAt: Long, graceMs: Long = ENFORCE_GRACE_MS): Boolean = openedAt > enforcedAt + graceMs

const val ENFORCE_GRACE_MS = 2_000L

/**
 * Apps we blocked earlier that should go back to normal: the tablet lists them, but the policy no longer manages them.
 * An app the tablet does not list right now is left alone, so a query that comes back short (early in boot, say)
 * can never undo a block.
 */
fun restorable(touched: Set<String>, listed: Set<String>, managed: Set<String>): List<String> =
    touched.filter { it in listed && it !in managed }
