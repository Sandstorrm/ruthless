package me.sandstorm.ruthless.guard

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.decodeFromJsonElement
import me.sandstorm.ruthless.core.api.ApiException
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.command.CommandResult
import me.sandstorm.ruthless.core.command.GuardUpdate
import me.sandstorm.ruthless.core.model.Command
import me.sandstorm.ruthless.core.model.UpdateGuardParams

private const val TAG = "GuardUpdater"
private const val ACTION_RESULT = "me.sandstorm.ruthless.guard.UPDATE_RESULT"

/**
 * `update_guard`: replaces this Guard with the newer APK the server hosts (spec: Architecture > Agent updates). It works in
 * two parts because installing ends this process: [stage] downloads and checks the file and is what the command answers
 * for; [installStaged] runs after the ack has gone out and starts the install. As Device Owner the install needs no tap.
 * "Block installs" would stop it, so it is lifted the way the PIN screen lifts it (a five minute override that the new
 * Guard ends as soon as it starts, see [finishIfUpdated]).
 */
class GuardUpdater(private val context: Context, private val store: GuardStore, private val liftInstallBlock: () -> Unit) {
    private var staged: Pair<File, UpdateGuardParams>? = null

    /** Downloads the APK and checks it against the command. The result is the ack: `done` means the install is about to start. */
    @Synchronized
    fun stage(command: Command): CommandResult {
        val params = try {
            command.params?.let { GuardJson.decodeFromJsonElement<UpdateGuardParams>(it) }
        } catch (e: IllegalArgumentException) {
            null
        } ?: return CommandResult.rejected("update_guard needs version, sha256 and bytes")
        GuardUpdate.refusal(BuildConfig.REPO_VERSION, params)?.let { return CommandResult.rejected(it) }
        val pairing = store.pairing ?: return CommandResult.failed("Not paired")
        val file = File(context.cacheDir, "guard-update.apk").also { it.delete() }
        try {
            val servers = GuardServers.of(context) ?: return CommandResult.failed("Not paired")
            val (size, sha) = servers.call(pairing.deviceToken) { it.downloadGuardApk(file) }.value
            GuardUpdate.mismatch(params, size, sha)?.let { file.delete(); return CommandResult.failed(it) }
        } catch (e: ApiException) {
            file.delete()
            return CommandResult.failed("The server answered HTTP ${e.status} for the download")
        } catch (e: IOException) {
            file.delete()
            return CommandResult.failed("Could not download the update: ${e.message ?: e.javaClass.simpleName}")
        }
        staged = file to params
        return CommandResult.done("Installing version ${params.version}")
    }

    /** Starts the install of what [stage] checked. Does nothing when nothing is staged. The process usually ends inside this call. */
    @Synchronized
    fun installStaged() {
        val (file, params) = staged ?: return
        staged = null
        try {
            store.updatingTo = params.version
            store.installsOverrideBoot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            store.installsOverrideUntil = SystemClock.elapsedRealtime() + INSTALLS_OVERRIDE_MS
            liftInstallBlock()
            EventLog.record(context, "guard_update", "from" to BuildConfig.REPO_VERSION, "to" to params.version)
            val installer = context.packageManager.packageInstaller
            val session = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(file.length())
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(session)
            installer.openSession(id).use { s ->
                file.inputStream().use { input -> s.openWrite("guard.apk", 0, file.length()).use { out -> input.copyTo(out); s.fsync(out) } }
                // The installer fills in the result, so the intent must be mutable.
                val result = PendingIntent.getBroadcast(
                    context, id, Intent(ACTION_RESULT).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                s.commit(result.intentSender)
            }
            // Written down at once, with what could hold an install back: Android may finish it later than this (a screen that is off, Doze).
            EventLog.record(context, "guard_update_committed", "to" to params.version, "sessionId" to id, *PowerState.snapshot(context))
            watchSession(id)
        } catch (e: Exception) {
            Log.w(TAG, "Could not start the install", e)
            failed(context, store, "Could not start the install: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Writes down what Android does with the install session until the process ends: active or waiting, and how it finished. */
    private fun watchSession(id: Int) {
        val installer = context.packageManager.packageInstaller
        installer.registerSessionCallback(object : PackageInstaller.SessionCallback() {
            override fun onCreated(sessionId: Int) {}
            override fun onBadgingChanged(sessionId: Int) {}
            override fun onProgressChanged(sessionId: Int, progress: Float) {}
            override fun onActiveChanged(sessionId: Int, active: Boolean) {
                if (sessionId == id) EventLog.record(context, "guard_update_session", "sessionId" to id, "event" to if (active) "active" else "inactive")
            }
            override fun onFinished(sessionId: Int, success: Boolean) {
                if (sessionId != id) return
                EventLog.record(context, "guard_update_session", "sessionId" to id, "event" to "finished", "success" to success)
                installer.unregisterSessionCallback(this)
            }
        }, Handler(Looper.getMainLooper()))
    }

    companion object {
        /** Ends the override and writes the failure down. The ack already said `done`, so the log is where this shows. */
        fun failed(context: Context, store: GuardStore, why: String) {
            store.updatingTo = 0
            store.installsOverrideUntil = 0
            File(context.cacheDir, "guard-update.apk").delete()
            EventLog.record(context, "guard_update_failed", "to" to store.updatingFailedTo, "reason" to why)
            GuardService.notifyInstallsOverride(context) // Puts "Block installs" back now rather than when the five minutes end.
        }

        /**
         * Called when the service starts. If an update was under way and this Guard is the new version, ends the install
         * override, logs `guard_updated` and tidies the downloaded file. Returns true when it did.
         */
        fun finishIfUpdated(context: Context, store: GuardStore): Boolean {
            val to = store.updatingTo
            if (to == 0 || BuildConfig.REPO_VERSION < to) return false
            store.updatingTo = 0
            store.installsOverrideUntil = 0
            File(context.cacheDir, "guard-update.apk").delete()
            EventLog.record(context, "guard_updated", "version" to BuildConfig.REPO_VERSION)
            return true
        }
    }
}

/** Hears how the installer got on. A success replaces this process before it arrives, so what it reports is a failure. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        // Every answer is written down, not only a failure: a status that is neither (waiting for the user, say) explains a slow install.
        EventLog.record(context, "guard_update_status", "status" to status, "message" to intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        if (status == PackageInstaller.STATUS_SUCCESS) return
        val store = GuardStore(context)
        val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
        Log.w(TAG, "The update did not install: $why")
        GuardUpdater.failed(context, store, why)
    }
}
