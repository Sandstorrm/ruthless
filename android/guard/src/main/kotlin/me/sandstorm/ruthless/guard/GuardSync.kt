package me.sandstorm.ruthless.guard

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.IOException
import me.sandstorm.ruthless.core.api.ApiException
import me.sandstorm.ruthless.core.api.GuardApi
import me.sandstorm.ruthless.core.api.PolicyPull
import me.sandstorm.ruthless.core.model.AppInventory
import me.sandstorm.ruthless.core.model.Capabilities
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.Platform
import me.sandstorm.ruthless.core.policy.mergePolicy

private const val TAG = "GuardSync"

sealed interface SyncOutcome {
    data object NotPaired : SyncOutcome
    /** The server could not be reached. The Guard keeps enforcing the cached policy. */
    data class Offline(val reason: String) : SyncOutcome
    /** The server refused our token. The Guard keeps enforcing the cached policy. */
    data object Unauthorized : SyncOutcome
    data object Unchanged : SyncOutcome
    data class Updated(val bundleVersion: Long) : SyncOutcome
}

/** What this Guard can enforce. Only list what is implemented: the panel greys out the rest. */
val GUARD_FEATURES = setOf("app_block", "app_hide", "app_suspend", "always_on_apps", "show_system_apps", "logging", "app_inventory", "block_installs", "offline_pin")

/**
 * Pairing, policy sync and enforcement. The server wins: whatever bundle it sends replaces the cached one.
 * The cached bundle is what keeps being enforced while the tablet is offline.
 */
class GuardSync(private val context: Context) {
    private val store = GuardStore(context)
    private val enforcer = Enforcer(context, store)
    private val owner = DeviceOwner(context)
    private val installedApps = InstalledApps(context)

    val pairing: Pairing? get() = store.pairing

    fun capabilities() = Capabilities(
        platform = Platform.ANDROID,
        version = BuildConfig.REPO_VERSION,
        features = GUARD_FEATURES,
        osVersion = "Android ${Build.VERSION.RELEASE} (${Build.MANUFACTURER} ${Build.MODEL})",
    )

    /** Blocking. Exchanges the one-time pairing token for the device token, and stores it. Throws on failure. */
    fun pair(serverUrl: String, pairingToken: String) {
        val url = serverUrl.trim().trimEnd('/')
        val res = GuardApi(url).pair(pairingToken)
        store.pairing = Pairing(url, res.deviceId, res.userId, res.deviceToken)
        // A tablet that is set up again shows a fresh start in its history.
        EventLog.record(
            context, "setup", "version" to BuildConfig.REPO_VERSION, "deviceId" to res.deviceId, "userId" to res.userId,
            "osVersion" to "Android ${Build.VERSION.RELEASE} (${Build.MANUFACTURER} ${Build.MODEL})",
        )
    }

    /** Blocking. [reportCapabilities] is true on the first sync after the service starts or the network returns. */
    @Synchronized
    fun sync(reportCapabilities: Boolean): SyncOutcome {
        val p = store.pairing ?: return SyncOutcome.NotPaired
        val api = GuardApi(p.serverUrl, p.deviceToken)
        return try {
            if (reportCapabilities) api.reportCapabilities(capabilities())
            reportApps(api, force = reportCapabilities)
            val outcome = when (val pull = api.pullPolicy(store.loadBundle()?.bundleVersion)) {
                PolicyPull.NotModified -> SyncOutcome.Unchanged
                is PolicyPull.Updated -> {
                    if (pull.bundle.removalRequested == true) {
                        // The admin asked for this device to be removed. Nothing else matters now.
                        GuardRemoval.removeRemotely(context)
                        return SyncOutcome.Unchanged
                    }
                    store.saveBundle(pull.raw)
                    enforceCached()
                    EventLog.record(context, "policy_applied", "bundleVersion" to pull.bundle.bundleVersion)
                    SyncOutcome.Updated(pull.bundle.bundleVersion)
                }
            }
            uploadLogs(api)
            sendUnsentAcks(api)
            outcome
        } catch (e: ApiException) {
            Log.w(TAG, "Server said ${e.status}")
            if (e.status == 401) SyncOutcome.Unauthorized else SyncOutcome.Offline("HTTP ${e.status}")
        } catch (e: IOException) {
            Log.i(TAG, "Offline: ${e.message}")
            SyncOutcome.Offline(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Sends the installed apps when they changed since the last report (or [force]). Checking costs one package
     * query; reading the labels only happens when there is something to send. A failure is retried on the next sync.
     */
    private fun reportApps(api: GuardApi, force: Boolean) {
        try {
            val current = installedApps.list()
            val fingerprint = current.map { Triple(it.packageName, it.hasLauncherIcon, it.isSystem) }.sortedBy { it.first }.hashCode()
            if (!force && fingerprint == store.reportedAppsHash) return
            val apps = installedApps.list(withLabels = true).map { InstalledApp(it.packageName, it.label, it.hasLauncherIcon, it.isSystem) }
            api.reportApps(AppInventory(apps))
            store.reportedAppsHash = fingerprint
        } catch (e: IOException) {
            Log.i(TAG, "App report failed, will retry: ${e.message}")
        }
    }

    /** Sends queued log entries. A failure leaves them queued for the next sync and does not change the sync outcome. */
    private fun uploadLogs(api: GuardApi) {
        try {
            EventLog.get(context).flush { batch ->
                api.uploadLogs(batch).also { r ->
                    if (r.flagged.isNotEmpty()) Log.w(TAG, "Server flagged the log chain: ${r.flagged.joinToString { "${it.kind}@${it.seq}" }}")
                }
            }
        } catch (e: IOException) {
            Log.i(TAG, "Log upload failed, will retry: ${e.message}")
        }
    }

    /** Posts command acks that could not go over the live channel. A failure leaves them for the next sync. */
    private fun sendUnsentAcks(api: GuardApi) {
        val unsent = store.ackLedger.unsent()
        if (unsent.isEmpty()) return
        try {
            api.ackCommands(unsent)
            unsent.forEach { store.ackLedger.markSent(it.commandId) }
        } catch (e: IOException) {
            Log.i(TAG, "Ack upload failed, will retry: ${e.message}")
        }
    }

    /** Enforces the last bundle the server sent. Does nothing until the first policy has arrived. */
    @Synchronized
    fun enforceCached() {
        val bundle = store.loadBundle() ?: return
        enforcer.enforce(mergePolicy(bundle.shared, bundle.user))
    }

    /** Grants the Guard the permissions it needs without asking anyone. Safe to call repeatedly. */
    fun grantOwnPermissions() {
        if (!owner.isOwner) return
        grant("android.permission.PACKAGE_USAGE_STATS") // Read app usage for the log.
        grant("android.permission.ACCESS_LOCAL_NETWORK")
        grant("android.permission.CAMERA") // The pairing scanner. Android may refuse this and ask on screen instead.
    }

    private fun grant(perm: String) {
        try {
            // Not every permission exists on every Android version (ACCESS_LOCAL_NETWORK needs 17).
            context.packageManager.getPermissionInfo(perm, 0)
            val ok = owner.dpm.setPermissionGrantState(owner.admin, context.packageName, perm, android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
            Log.i(TAG, "Granted $perm: $ok")
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            Log.i(TAG, "$perm does not exist on this Android version, skipped")
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not grant $perm", e)
        }
    }
}
