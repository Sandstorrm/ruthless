package me.sandstorm.ruthless.guard

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import android.view.inputmethod.InputMethodManager
import me.sandstorm.ruthless.core.policy.EffectivePolicy

private const val TAG = "GuardEnforcer"

/** Applies the effective policy to the installed apps with Device Owner calls: hide or suspend what is blocked. */
class Enforcer(private val context: Context, private val store: GuardStore) {
    private val owner = DeviceOwner(context)
    private val pm: PackageManager = context.packageManager

    /**
     * Brings every manageable app in line with [policy]. Only changes what differs, so it is cheap to call often.
     * Returns without doing anything when the Guard is not Device Owner.
     */
    @Synchronized
    fun enforce(policy: EffectivePolicy) {
        if (!owner.isOwner) {
            Log.w(TAG, "Not Device Owner, nothing enforced")
            return
        }
        val apps = installedApps()
        val desired = desiredStates(policy, apps, protectedPackages())
        val touched = HashSet(store.touchedPackages)

        // Apps we changed before that the policy no longer manages go back to normal.
        for (pkg in restorable(touched, apps.mapTo(HashSet()) { it.packageName }, desired.keys)) {
            if (apply(pkg, Desired.ALLOWED)) touched.remove(pkg)
        }
        for ((pkg, state) in desired) {
            if (!apply(pkg, state)) continue
            if (state == Desired.ALLOWED) touched.remove(pkg) else touched.add(pkg)
        }
        store.touchedPackages = touched
        Log.i(TAG, "Enforced ${desired.size} apps, ${desired.count { it.value != Desired.ALLOWED }} blocked")
    }

    /** True when the app now matches [state]. */
    private fun apply(pkg: String, state: Desired): Boolean {
        val dpm = owner.dpm
        val admin = owner.admin
        return try {
            val hidden = dpm.isApplicationHidden(admin, pkg)
            if (state == Desired.HIDDEN) return hidden || dpm.setApplicationHidden(admin, pkg, true)
            // A hidden app can't be asked whether it is suspended, so unhide it first.
            if (hidden && !dpm.setApplicationHidden(admin, pkg, false)) return false
            val wantSuspended = state == Desired.SUSPENDED
            if (dpm.isPackageSuspended(admin, pkg) == wantSuspended) return true
            dpm.setPackagesSuspended(admin, arrayOf(pkg), wantSuspended).isEmpty()
        } catch (e: PackageManager.NameNotFoundException) {
            true // Gone since we listed it.
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not set $pkg to $state", e)
            false
        }
    }

    /**
     * Installed apps, including ones we have hidden (a hidden app only shows up with MATCH_UNINSTALLED_PACKAGES).
     * Apps the user or system disabled are skipped. "Disabled until used" apps (Samsung preloads such as Chrome)
     * report `enabled = false` but are launchable, so they count.
     */
    private fun installedApps(): List<Candidate> {
        // Direct boot flags: before the first unlock a query only returns direct-boot-aware apps without them.
        val flags = (PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE).toLong()
        val launcher = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.ResolveInfoFlags.of(flags),
        ).mapTo(HashSet()) { it.activityInfo.packageName }
        return pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags))
            .filter { isInstalled(it) && isUsable(it) }
            .map { Candidate(it.packageName, it.packageName in launcher, (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) }
    }

    private fun isInstalled(ai: ApplicationInfo) =
        (ai.flags and ApplicationInfo.FLAG_INSTALLED) != 0 || owner.dpm.isApplicationHidden(owner.admin, ai.packageName)

    private fun isUsable(ai: ApplicationInfo): Boolean {
        if (ai.enabled) return true
        return try {
            pm.getApplicationEnabledSetting(ai.packageName) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /**
     * Never blocked, whatever the policy says, so the tablet can't be bricked: the Guard, the home launcher(s),
     * the enabled keyboards and the core system packages.
     */
    private fun protectedPackages(): Set<String> {
        val result = hashSetOf(context.packageName, "android", "com.android.systemui")
        // Only the home app in use. Other apps (Settings has a fallback one) also answer to the HOME intent.
        val home = pm.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
        )?.activityInfo?.packageName
        if (home != null && home != "android") {
            result.add(home)
        } else {
            // No default home chosen: keep every home app usable rather than risk hiding the one that gets used.
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.ResolveInfoFlags.of(0))
                .forEach { result.add(it.activityInfo.packageName) }
        }
        context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.forEach { result.add(it.packageName) }
        return result
    }
}
