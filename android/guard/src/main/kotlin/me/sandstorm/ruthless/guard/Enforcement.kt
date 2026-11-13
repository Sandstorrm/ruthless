package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.isManageable
import me.sandstorm.ruthless.core.rules.RuleVerdict

/** The Play Store. It is hidden unless the policy keeps it on (`playStoreEnabled`) or the tablet is docked (schema/RULES.md, "Play Store"). */
const val PLAY_STORE = "com.android.vending"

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
 * The Play Store is hidden unless `playStoreEnabled` or [docked], and then follows the rules but not the app lists.
 */
fun desiredStates(policy: EffectivePolicy, candidates: Collection<Candidate>, protected: Set<String>, rules: RuleView? = null, docked: Boolean = false): Map<String, Desired> {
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
            c.packageName == PLAY_STORE && !(policy.playStoreEnabled || docked) -> Desired.HIDDEN
            c.packageName != PLAY_STORE && appAccess(policy, c.packageName) == AppAccess.BLOCKED -> blocked
            rules?.verdict?.reasonFor(c.packageName) != null -> Desired.SUSPENDED
            else -> Desired.ALLOWED
        }
    }
    return result
}

/**
 * Apps we blocked earlier that should go back to normal: the tablet lists them, but the policy no longer manages them.
 * An app the tablet does not list right now is left alone, so a query that comes back short (early in boot, say)
 * can never undo a block.
 */
fun restorable(touched: Set<String>, listed: Set<String>, managed: Set<String>): List<String> =
    touched.filter { it in listed && it !in managed }
