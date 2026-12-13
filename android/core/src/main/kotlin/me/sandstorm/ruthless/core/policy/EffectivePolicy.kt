package me.sandstorm.ruthless.core.policy

import me.sandstorm.ruthless.core.model.AppSettings
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.TimeoutSettings
import me.sandstorm.ruthless.core.model.UserPolicy

/** Implements schema/MERGE.md. The TypeScript version in server/src/lib/merge.ts must behave identically. */

/** Restrictions after defaults are applied. Every field defaults to true except [allowUsbDebugging]. */
data class EffectiveRestrictions(
    val blockFactoryReset: Boolean = true,
    val blockSafeMode: Boolean = true,
    val blockAddUsers: Boolean = true,
    val blockUninstallAgent: Boolean = true,
    val blockUnknownSources: Boolean = true,
    val blockVpnChanges: Boolean = true,
    val blockDateTimeChanges: Boolean = true,
    val blockAccountChanges: Boolean = true,
    val blockInstalls: Boolean = true,
    val blockUserSwitching: Boolean = true,
    val allowUsbDebugging: Boolean = true,
)

/** What a timeout does, after defaults are applied (not whether one is on). */
data class EffectiveTimeout(
    val allow: TimeoutSettings.Allow = TimeoutSettings.Allow.NONE,
    val message: String = "",
    val warnMinutes: Int = 0,
)

data class EffectivePolicy(
    val mode: SharedPolicy.Mode,
    val apps: Set<String>,
    val blockedBehaviour: SharedPolicy.BlockedBehaviour,
    val whitelist: Set<String>,
    val blacklist: Set<String>,
    val showSystemApps: Boolean,
    val alwaysOnApps: Set<String>,
    val appSettings: Map<String, AppSettings>,
    val dailyResetTime: String,
    val playStoreWhileDocked: Boolean,
    val restrictions: EffectiveRestrictions,
    /** Enabled rules only. Shared rules first (replaced in place by a User rule with the same id), then User-only rules. */
    val rules: List<Rule>,
    /** What a new app gets (`NewAppsPolicy.kt`): the User's `access` and `timer` over the shared ones. */
    val newApps: NewApps = NewApps(),
    /** Apps already decided on; null means no app is new yet. Shared only. */
    val knownApps: Set<String>? = null,
    val timeout: EffectiveTimeout = EffectiveTimeout(),
)

enum class AppAccess { ALLOWED, BLOCKED }

private fun mergeRules(shared: List<Rule>, user: List<Rule>): List<Rule> {
    val byId = user.associateBy { it.id }
    val merged = shared.map { byId[it.id] ?: it }.toMutableList()
    val sharedIds = shared.mapTo(HashSet()) { it.id }
    user.filterTo(merged) { it.id !in sharedIds }
    return merged.filter { it.enabled != false }
}

fun mergePolicy(shared: SharedPolicy, user: UserPolicy, playStoreWhileDocked: Boolean = true): EffectivePolicy {
    val d = EffectiveRestrictions()
    val s = shared.restrictions
    val u = user.restrictions
    return EffectivePolicy(
        mode = shared.mode ?: SharedPolicy.Mode.WHITELIST,
        apps = shared.apps ?: emptySet(),
        blockedBehaviour = shared.blockedBehaviour ?: SharedPolicy.BlockedBehaviour.HIDDEN,
        whitelist = user.whitelist ?: emptySet(),
        blacklist = user.blacklist ?: emptySet(),
        showSystemApps = user.showSystemApps ?: shared.showSystemApps ?: false,
        alwaysOnApps = user.alwaysOnApps ?: shared.alwaysOnApps ?: emptySet(),
        appSettings = (shared.appSettings ?: emptyMap()) + (user.appSettings ?: emptyMap()),
        dailyResetTime = user.dailyResetTime ?: shared.dailyResetTime ?: "04:00",
        playStoreWhileDocked = playStoreWhileDocked,
        restrictions = EffectiveRestrictions(
            blockFactoryReset = u?.blockFactoryReset ?: s?.blockFactoryReset ?: d.blockFactoryReset,
            blockSafeMode = u?.blockSafeMode ?: s?.blockSafeMode ?: d.blockSafeMode,
            blockAddUsers = u?.blockAddUsers ?: s?.blockAddUsers ?: d.blockAddUsers,
            blockUninstallAgent = u?.blockUninstallAgent ?: s?.blockUninstallAgent ?: d.blockUninstallAgent,
            blockUnknownSources = u?.blockUnknownSources ?: s?.blockUnknownSources ?: d.blockUnknownSources,
            blockVpnChanges = u?.blockVpnChanges ?: s?.blockVpnChanges ?: d.blockVpnChanges,
            blockDateTimeChanges = u?.blockDateTimeChanges ?: s?.blockDateTimeChanges ?: d.blockDateTimeChanges,
            blockAccountChanges = u?.blockAccountChanges ?: s?.blockAccountChanges ?: d.blockAccountChanges,
            blockInstalls = u?.blockInstalls ?: s?.blockInstalls ?: d.blockInstalls,
            blockUserSwitching = u?.blockUserSwitching ?: s?.blockUserSwitching ?: d.blockUserSwitching,
            allowUsbDebugging = u?.allowUsbDebugging ?: s?.allowUsbDebugging ?: d.allowUsbDebugging,
        ),
        rules = mergeRules(shared.rules ?: emptyList(), user.rules ?: emptyList()),
        newApps = NewApps(access = user.newApps?.access ?: shared.newApps?.access, timer = user.newApps?.timer ?: shared.newApps?.timer),
        knownApps = shared.knownApps,
        timeout = EffectiveTimeout(
            allow = user.timeout?.allow ?: shared.timeout?.allow ?: TimeoutSettings.Allow.NONE,
            message = user.timeout?.message ?: shared.timeout?.message ?: "",
            warnMinutes = user.timeout?.warnMinutes ?: shared.timeout?.warnMinutes ?: 0,
        ),
    )
}

/** Access for an app that is manageable (see [isManageable]). Always-on apps do not bypass this. */
fun appAccess(p: EffectivePolicy, app: String): AppAccess = when {
    app in p.blacklist -> AppAccess.BLOCKED
    app in p.whitelist -> AppAccess.ALLOWED
    p.mode == SharedPolicy.Mode.WHITELIST -> if (app in p.apps) AppAccess.ALLOWED else AppAccess.BLOCKED
    else -> if (app in p.apps) AppAccess.BLOCKED else AppAccess.ALLOWED
}

/** Apps with a launcher icon are always managed. Other system apps only when showSystemApps is on. */
fun isManageable(p: EffectivePolicy, hasLauncherIcon: Boolean, isSystem: Boolean): Boolean =
    hasLauncherIcon || (isSystem && p.showSystemApps)
