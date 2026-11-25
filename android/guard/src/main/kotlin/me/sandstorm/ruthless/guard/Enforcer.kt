package me.sandstorm.ruthless.guard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import me.sandstorm.ruthless.core.policy.EffectivePolicy

private const val TAG = "GuardEnforcer"

/** Applies the effective policy with Device Owner calls: hide or suspend blocked apps, and block installs. */
class Enforcer(private val context: Context, private val store: GuardStore) {
    private val owner = DeviceOwner(context)
    private val pm: PackageManager = context.packageManager
    private val installed = InstalledApps(context)

    /**
     * Brings every manageable app in line with [policy] and the [rules] (limits, schedules, grants), and [docked]
     * (installs are allowed, and the Play Store shows, only while docked with the screen off, [screenOn] false). Only changes what
     * differs, so it is cheap to call often.
     * Returns without doing anything when the Guard is not Device Owner.
     */
    @Synchronized
    fun enforce(policy: EffectivePolicy, rules: RuleView? = null, docked: Boolean = false, screenOn: Boolean = false) {
        if (!owner.isOwner) {
            Log.w(TAG, "Not Device Owner, nothing enforced")
            return
        }
        // A docked tablet with its screen off may install and update (the Play Store runs overnight), see schema/RULES.md.
        applyInstallRestriction(policy.restrictions.blockInstalls && !installsOverridden() && !installsLifted(docked, screenOn))
        // Other Android users (Guest above all) are outside the Device Owner's app blocks: a switch to one bypasses the policy.
        applyRestriction(UserManager.DISALLOW_USER_SWITCH, policy.restrictions.blockUserSwitching)
        val apps = installed.list()
        val desired = desiredStates(policy, apps, protectedPackages(), rules, docked, screenOn)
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

    /** The state [pkg] should be in right now, or null when the policy does not manage it (the Guard, the home app, keyboards, system apps with no icon). Null too when the Guard is not Device Owner, which enforces nothing. */
    fun desiredFor(pkg: String, policy: EffectivePolicy, rules: RuleView?, docked: Boolean, screenOn: Boolean): Desired? {
        if (!owner.isOwner) return null
        return desiredStates(policy, installed.list().filter { it.packageName == pkg }, protectedPackages(), rules, docked, screenOn)[pkg]
    }

    /** The PIN screen lifted "Block installs" for a few minutes and they have not passed yet. A restart ends it. */
    private fun installsOverridden(): Boolean = overrideActive(
        store.installsOverrideUntil, store.installsOverrideBoot, SystemClock.elapsedRealtime(),
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1),
    )

    /** Sets the install restriction to [blocked], touching it only when it differs. A failure is logged and retried on the next pass. */
    private fun applyInstallRestriction(blocked: Boolean) = applyRestriction(UserManager.DISALLOW_INSTALL_APPS, blocked)

    /** Sets the user restriction [key] to [blocked], touching it only when it differs. A failure is logged and retried on the next pass. */
    private fun applyRestriction(key: String, blocked: Boolean) {
        try {
            val set = owner.dpm.getUserRestrictions(owner.admin).getBoolean(key)
            if (set == blocked) return
            if (blocked) owner.dpm.addUserRestriction(owner.admin, key)
            else owner.dpm.clearUserRestriction(owner.admin, key)
            Log.i(TAG, "Restriction $key ${if (blocked) "set" else "cleared"}")
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not set the restriction $key", e)
        }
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
