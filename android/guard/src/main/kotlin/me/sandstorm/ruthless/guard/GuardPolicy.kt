package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.policy.withNewApps

/**
 * The policy as the Guard enforces it: the bundle merged, then every installed app the policy has not decided on yet
 * given what a new app gets (schema/MERGE.md, "New apps"). The apps come from the last [InstalledApps.list], which
 * the enforcement pass refreshes first.
 */
fun effectivePolicy(bundle: PolicyBundle): EffectivePolicy =
    withNewApps(
        mergePolicy(bundle.shared, bundle.user, bundle.playStoreWhileDocked ?: true),
        InstalledApps.lastSeen.map { InstalledApp(it.packageName, it.label, it.hasLauncherIcon, it.isSystem) },
    )
