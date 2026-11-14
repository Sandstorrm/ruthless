package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.isManageable
import me.sandstorm.ruthless.core.rules.RuleVerdict

/** The Play Store. It is hidden unless the policy keeps it on (`playStoreEnabled`) or the tablet is docked with the screen off (schema/RULES.md, "Play Store"). */
const val PLAY_STORE = "com.android.vending"

/** Whether Block installs is lifted: only while the tablet is [docked] and the screen is off, the same window the Play Store updates in. */
fun installsLifted(docked: Boolean, screenOn: Boolean): Boolean = docked && !screenOn

/**
 * Whether the Play Store is unhidden. Switched on in the policy, it always is. Otherwise only while the tablet is [docked]
 * and the screen is off: it can update apps in the background overnight, but nobody can open it while the screen is on.
 */
fun playStoreShown(policy: EffectivePolicy, docked: Boolean, screenOn: Boolean): Boolean = policy.playStoreEnabled || (docked && !screenOn)

/** An installed app as the Enforcer sees it. No Android types, so the decision below is unit testable. */
data class Candidate(val packageName: String, val hasLauncherIcon: Boolean, val isSystem: Boolean, val label: String = packageName)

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
 * The Play Store is hidden unless `playStoreEnabled`, or the tablet is [docked] and the screen is off ([screenOn] false, see
 * [playStoreShown]), and then follows the rules but not the app lists.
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
            // The Play Store answers to docking and its own switch, not to the app lists.
            c.packageName == PLAY_STORE && !playStoreShown(policy, docked, screenOn) -> Desired.HIDDEN
            c.packageName != PLAY_STORE && appAccess(policy, c.packageName) == AppAccess.BLOCKED -> blocked
            rules?.verdict?.reasonFor(c.packageName) != null -> Desired.SUSPENDED
            else -> Desired.ALLOWED
        }
    }
    return result
}

/**
 * Why [pkg] is blocked, for the log: `play_store` (hidden by its own switch), `play_store_screen_on` (docked, but the screen is on), `policy` (the app lists), or what the rules say (`daily_limit`, `schedule`,
 * `restricted_day`). Only meaningful for an app [desiredStates] does not allow, and follows its order of precedence.
 */
fun blockReasonOf(policy: EffectivePolicy, pkg: String, rules: RuleView?, docked: Boolean = false, screenOn: Boolean = false): String = when {
    pkg == PLAY_STORE && !playStoreShown(policy, docked, screenOn) -> if (docked && !policy.playStoreEnabled) "play_store_screen_on" else "play_store"
    pkg != PLAY_STORE && appAccess(policy, pkg) == AppAccess.BLOCKED -> "policy"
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
