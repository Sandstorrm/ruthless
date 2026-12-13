package me.sandstorm.ruthless.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import java.io.IOException
import kotlin.concurrent.thread

private const val TAG = "GuardRemoval"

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
        val servers = GuardServers.of(context) ?: return ServerNotice.NotPaired
        return try {
            EventLog.get(context).flush { batch -> servers.call(p.deviceToken) { it.uploadLogs(batch) }.value }
            servers.call(p.deviceToken) { it.unregister() }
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
        TimeoutLock(context, store).release()
        store.forgetEverything()
        Thread.sleep(800)

        val owner = DeviceOwner(context)
        if (!owner.isOwner) return listOf("Not Device Owner, nothing to undo")
        val problems = mutableListOf<String>()
        val dpm = owner.dpm
        val admin = owner.admin
        // So the uninstall notification can show once the Guard is no longer Device Owner.
        runCatching { dpm.setPermissionGrantState(admin, context.packageName, "android.permission.POST_NOTIFICATIONS", DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) }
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

    @Volatile private var removing = false

    /** How long the Guard waits for a Dock to uninstall it before it asks for the uninstall itself. */
    private const val DOCK_UNINSTALL_WAIT_MS = 60_000L

    /**
     * The admin removed this device in the panel. Does the same as the hidden removal screen, with no PIN: tells the
     * server, undoes the Guard's changes, gives up Device Owner and asks for the uninstall. Runs on its own thread
     * because it stops the service that called it. Safe to call again while it runs.
     *
     * With [dockUninstalls] a Dock sees the tablet and removes the Guard over ADB once Device Owner is given up, with no
     * prompt, so the Guard stays quiet for a minute. It is gone by then (the uninstall ends this process) or it asks.
     */
    fun removeRemotely(context: Context, dockUninstalls: Boolean = false) {
        if (removing) return
        removing = true
        val app = context.applicationContext
        thread(name = "guard-removal") {
            try {
                val told = tellServer(app)
                if (told is ServerNotice.Failed) Log.w(TAG, "Removing anyway, the server was not told: ${told.reason}")
                releaseDevice(app)
                if (dockUninstalls) Thread.sleep(DOCK_UNINSTALL_WAIT_MS)
                requestUninstall(app)
            } catch (e: Exception) {
                Log.e(TAG, "Remote removal failed", e)
                removing = false
            }
        }
    }

    /**
     * Opens Android's uninstall prompt for the Guard. Someone has to confirm it on the tablet. From a background
     * thread the prompt may not be allowed to open, so a notification carries the same prompt as a fallback.
     */
    fun requestUninstall(context: Context) {
        val delete = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(delete)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not open the uninstall prompt directly", e)
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("removal", "Guard removal", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(
            2,
            Notification.Builder(context, "removal")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Guard is ready to be removed")
                .setContentText("Tap to confirm the uninstall.")
                .setContentIntent(PendingIntent.getActivity(context, 0, delete, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build(),
        )
    }
}
