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
     * Labels and install dates cost a lookup per app, so they are only read when [withLabels] is set.
     */
    fun list(withLabels: Boolean = false): List<Candidate> = read(withLabels).also { lastSeen = it }

    private fun read(withLabels: Boolean): List<Candidate> {
        // Direct boot flags: before the first unlock a query only returns direct-boot-aware apps without them.
        val flags = (PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE).toLong()
        // An app has an icon the user can reach when it is in the drawer, or when One UI's search lists it (an extension app).
        val launcher = HashSet<String>()
        for (category in ICON_CATEGORIES) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), PackageManager.ResolveInfoFlags.of(flags))
                .mapTo(launcher) { it.activityInfo.packageName }
        }
        return pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags))
            .filter { isInstalled(it) && isUsable(it) }
            .map {
                val system = (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                Candidate(
                    it.packageName, it.packageName in launcher, system,
                    label = if (withLabels) pm.getApplicationLabel(it).toString() else it.packageName,
                    // Only what the report needs, and nothing for system apps: they came with the device.
                    installedAt = if (withLabels && !system) firstInstalled(it.packageName, flags) else null,
                )
            }
    }

    /** When the app was first installed; null if it went away while we were reading. */
    private fun firstInstalled(packageName: String, flags: Long): Long? = try {
        pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags)).firstInstallTime
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        /**
         * The categories that give an app an icon someone can tap. The launcher category is the drawer. The other two are One UI's search
         * categories: Samsung "extension apps" (AR Emoji, Avatar Stickers, Samsung Pass, Device care and so on) have no drawer icon but show
         * up in the launcher's search with an icon of their own, so they count as apps with an icon (spec, "Which apps count").
         */
        val ICON_CATEGORIES = listOf(
            Intent.CATEGORY_LAUNCHER,
            "com.samsung.android.scs.ai.search.category.SEARCHABLE_ACTIVITY",
            "com.samsung.android.smartsuggestions.search.category.SEARCHABLE_ACTIVITY",
        )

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
