package me.sandstorm.ruthless.guard

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Reads the apps installed on the tablet. Used by the Enforcer and for the inventory sent to the server. */
class InstalledApps(context: Context) {
    private val pm: PackageManager = context.packageManager
    private val owner = DeviceOwner(context)

    /**
     * Installed apps, including ones we have hidden (a hidden app only shows up with MATCH_UNINSTALLED_PACKAGES).
     * Apps the user or system disabled are skipped. "Disabled until used" apps (Samsung preloads such as Chrome)
     * report `enabled = false` but are launchable, so they count.
     * Labels cost a lookup per app, so they are only read when [withLabels] is set.
     */
    fun list(withLabels: Boolean = false): List<Candidate> = read(withLabels).also { lastSeen = it }

    private fun read(withLabels: Boolean): List<Candidate> {
        // Direct boot flags: before the first unlock a query only returns direct-boot-aware apps without them.
        val flags = (PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE).toLong()
        val launcher = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.ResolveInfoFlags.of(flags),
        ).mapTo(HashSet()) { it.activityInfo.packageName }
        return pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags))
            .filter { isInstalled(it) && isUsable(it) }
            .map {
                Candidate(
                    it.packageName, it.packageName in launcher, (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    label = if (withLabels) pm.getApplicationLabel(it).toString() else it.packageName,
                )
            }
    }

    companion object {
        /** What the last query found, so the rule engine can see which apps are new without asking the system every few seconds. Refreshed by every [list]. */
        @Volatile var lastSeen: List<Candidate> = emptyList()
    }

    private fun isInstalled(ai: ApplicationInfo) =
        (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0 || (owner.isOwner && owner.dpm.isApplicationHidden(owner.admin, ai.packageName))

    private fun isUsable(ai: ApplicationInfo): Boolean {
        if (ai.enabled) return true
        return try {
            pm.getApplicationEnabledSetting(ai.packageName) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}
