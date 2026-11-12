package me.sandstorm.ruthless.guard

import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import java.io.IOException
import me.sandstorm.ruthless.core.api.GuardApi

private const val TAG = "GuardRemoval"
private const val PLAY_STORE = "com.android.vending"

/** How far the server got. [Failed] carries what went wrong, for the screen. */
sealed interface ServerNotice {
    data object Told : ServerNotice
    data object NotPaired : ServerNotice
    data class Failed(val reason: String) : ServerNotice
}

/**
 * Removing the Guard from the tablet (spec: Offline PIN panel > Hidden removal screen). Two blocking steps, called from
 * a background thread: [tellServer], then [releaseDevice]; [requestUninstall] ends it.
 */
object GuardRemoval {
    /**
     * Writes `removal_started`, uploads the whole log queue and unregisters the device. The Guard will not be around
     * to upload later, so this is the one chance the server gets to hear about it.
     */
    fun tellServer(context: Context): ServerNotice {
        EventLog.record(context, "removal_started", "version" to BuildConfig.REPO_VERSION)
        val p = GuardStore(context).pairing ?: return ServerNotice.NotPaired
        val api = GuardApi(p.serverUrl, p.deviceToken)
        return try {
            EventLog.get(context).flush { api.uploadLogs(it) }
            api.unregister()
            ServerNotice.Told
        } catch (e: IOException) {
            Log.w(TAG, "Could not tell the server", e)
            ServerNotice.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Stops the Guard enforcing, undoes everything it changed itself (so nothing depends on Samsung doing it), then
     * gives up Device Owner. Returns what could not be undone; empty means clean.
     */
    fun releaseDevice(context: Context): List<String> {
        val store = GuardStore(context)
        val touched = store.touchedPackages
        // Stop everything that could hide an app again, and make a late pass find nothing to enforce.
        context.getSystemService(JobScheduler::class.java).cancelAll()
        context.stopService(Intent(context, GuardService::class.java))
        store.forgetEverything()
        Thread.sleep(800)

        val owner = DeviceOwner(context)
        if (!owner.isOwner) return listOf("Not Device Owner, nothing to undo")
        val problems = mutableListOf<String>()
        val dpm = owner.dpm
        val admin = owner.admin
        val flags = (PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE).toLong()
        val packages = (context.packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags)).map { it.packageName } + touched + PLAY_STORE).distinct()

        for (pkg in packages) {
            try {
                if (dpm.isApplicationHidden(admin, pkg) && !dpm.setApplicationHidden(admin, pkg, false)) problems += "unhide $pkg"
            } catch (e: RuntimeException) {
                problems += "unhide $pkg: ${e.message}"
            }
        }
        val suspended = packages.filter { runCatching { dpm.isPackageSuspended(admin, it) }.getOrDefault(false) }
        if (suspended.isNotEmpty()) {
            try {
                dpm.setPackagesSuspended(admin, suspended.toTypedArray(), false).forEach { problems += "unsuspend $it" }
            } catch (e: RuntimeException) {
                problems += "unsuspend: ${e.message}"
            }
        }
        try {
            for (key in dpm.getUserRestrictions(admin).keySet().toList()) dpm.clearUserRestriction(admin, key)
        } catch (e: RuntimeException) {
            problems += "restrictions: ${e.message}"
        }
        try {
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
            dpm.removeActiveAdmin(admin)
        } catch (e: RuntimeException) {
            problems += "device owner: ${e.message}"
        }
        if (problems.isNotEmpty()) Log.w(TAG, "Removal left problems: $problems")
        return problems
    }

    /** Opens Android's uninstall prompt for the Guard. Someone has to confirm it on the tablet. */
    fun requestUninstall(context: Context) {
        context.startActivity(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
