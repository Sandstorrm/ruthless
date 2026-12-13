package me.sandstorm.ruthless.guard

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import java.io.IOException
import me.sandstorm.ruthless.core.api.ApiException
import me.sandstorm.ruthless.core.api.GuardApi
import me.sandstorm.ruthless.core.api.PolicyPull
import me.sandstorm.ruthless.core.api.ServerIdentityException
import me.sandstorm.ruthless.core.api.cleanAddress
import me.sandstorm.ruthless.core.api.cleanAddresses
import me.sandstorm.ruthless.core.log.LogHead
import me.sandstorm.ruthless.core.model.AppInventory
import me.sandstorm.ruthless.core.model.Capabilities
import me.sandstorm.ruthless.core.model.Heartbeat
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.Platform
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.model.TimersReport

private const val TAG = "GuardSync"
private const val DEFAULT_HEARTBEAT_MS = 5 * 60 * 1000
/** The same blocked app showing up again within this long is one entry, not a stream. */
private const val FLAG_COOLDOWN_MS = 30_000L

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
val GUARD_FEATURES = setOf("app_block", "app_hide", "app_suspend", "always_on_apps", "show_system_apps", "logging", "app_inventory", "block_installs", "block_user_switching", "offline_pin", "rules_engine", "timed_grants", "volume_caps", "docking", "find_it", "current_app", "new_apps", "timeout")

/**
 * Pairing, policy sync and enforcement. The server wins: whatever bundle it sends replaces the cached one.
 * The cached bundle is what keeps being enforced while the tablet is offline.
 */
class GuardSync(private val context: Context) {
    private val store = GuardStore(context)
    private val enforcer = Enforcer(context, store)
    private val owner = DeviceOwner(context)
    private val installedApps = InstalledApps(context)
    val rules = RuleRuntime(context, store)
    val volume = VolumeEnforcer(context, store)

    val pairing: Pairing? get() = store.pairing

    fun capabilities() = Capabilities(
        platform = Platform.ANDROID,
        version = BuildConfig.REPO_VERSION,
        // Screenshots need the accessibility service, so the feature is only offered once it is on.
        features = if (ScreenshotService.isEnabled(context)) GUARD_FEATURES + "screenshot" else GUARD_FEATURES,
        osVersion = "Android ${Build.VERSION.RELEASE} (${Build.MANUFACTURER} ${Build.MODEL})",
    )

    /**
     * Blocking. Exchanges the one-time pairing token for the device token, and stores it. Throws on failure.
     * [serverUrl] is the primary address and [servers] the rest of the Server's list, in the order to try them. With a [key] the
     * Server must prove it holds it before the pairing token is sent; without one the Guard takes the key the Server proves
     * itself with, and pins that.
     */
    fun pair(serverUrl: String, pairingToken: String, servers: List<String> = emptyList(), key: String? = null) {
        val urls = cleanAddresses(listOf(serverUrl) + servers)
        val given = key?.trim()?.takeIf { it.isNotEmpty() }
        val set = GuardServers.fresh(context, urls, given)
        val res = set.call(null) { it.pair(pairingToken) }.value
        // What the Server answered with is signed, so a key inside it is the Server's own. It must agree with what we hold or learned.
        val known = given ?: set.trust.learned
        if (known != null && res.serverKey != null && res.serverKey != known) throw ServerIdentityException("The Server's key is not the one this pairing carries")
        val pinned = known ?: res.serverKey
        // A Guard that was paired before (installed over, or paired again) hands what it still holds to its old device
        // if it can, then starts a new chain: the server knows the new device only from its first entry, and numbers
        // carried over would read as entries missing.
        store.pairing?.let { old ->
            runCatching { EventLog.get(context).flush { batch -> GuardServers.fresh(context, old.addresses, old.serverKey).call(old.deviceToken) { it.uploadLogs(batch) }.value } }
        }
        // The pairing is set first so the reset clears the chain of the Server just paired with, not the old one's.
        store.pairing = Pairing(urls.first(), res.deviceId, res.userId, res.deviceToken, pinned, urls)
        EventLog.get(context).reset()
        // A tablet that is set up again shows a fresh start in its history.
        EventLog.record(
            context, "setup", "version" to BuildConfig.REPO_VERSION, "deviceId" to res.deviceId, "userId" to res.userId,
            "osVersion" to "Android ${Build.VERSION.RELEASE} (${Build.MANUFACTURER} ${Build.MODEL})",
            // The Dock exempts the Guard from battery optimization over ADB while it sets the tablet up; this records whether Android agrees.
            "batteryExempt" to (context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true),
        )
    }

    /** Blocking. [reportCapabilities] is true on the first sync after the service starts or the network returns. */
    @Synchronized
    fun sync(reportCapabilities: Boolean): SyncOutcome {
        val p = store.pairing ?: return SyncOutcome.NotPaired
        val servers = GuardServers.of(context) ?: return SyncOutcome.NotPaired
        return try {
            servers.call(p.deviceToken) { api -> syncWith(api, reportCapabilities) }.value
        } catch (e: ApiException) {
            Log.w(TAG, "Server said ${e.status}")
            if (e.status == 401) SyncOutcome.Unauthorized else SyncOutcome.Offline("HTTP ${e.status}")
        } catch (e: IOException) {
            Log.i(TAG, "Offline: ${e.message}")
            SyncOutcome.Offline(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun syncWith(api: GuardApi, reportCapabilities: Boolean): SyncOutcome {
        if (reportCapabilities) api.reportCapabilities(capabilities())
        reportApps(api, force = reportCapabilities)
        val pulled = api.pullPolicy(store.loadBundle()?.bundleVersion)
        // The server answered, so this is the best time we have: timers count on from here.
        api.serverTimeMs.takeIf { it > 0 }?.let { GuardClock.anchor(context, it) }
        val outcome = when (pulled) {
            PolicyPull.NotModified -> SyncOutcome.Unchanged
            is PolicyPull.Updated -> {
                if (pulled.bundle.removalRequested == true) {
                    // The admin asked for this device to be removed. Nothing else matters now.
                    GuardRemoval.removeRemotely(context, dockUninstalls = pulled.bundle.uninstallByDock == true)
                    return SyncOutcome.Unchanged
                }
                store.saveBundle(pulled.raw)
                enforceCached()
                EventLog.record(context, "policy_applied", "bundleVersion" to pulled.bundle.bundleVersion)
                SyncOutcome.Updated(pulled.bundle.bundleVersion)
            }
        }
        uploadLogs(api)
        sendUnsentAcks(api)
        sendTimers(api)
        return outcome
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
            val apps = installedApps.list(withLabels = true).map { InstalledApp(it.packageName, it.label, it.hasLauncherIcon, it.isSystem, it.installedAt) }
            api.reportApps(AppInventory(apps))
            store.reportedAppsHash = fingerprint
        } catch (e: IOException) {
            Log.i(TAG, "App report failed, will retry: ${e.message}")
        }
    }

    /**
     * Sends today's usage and the running grants, and keeps what the User's other devices used on the same day,
     * which counts towards shared daily limits. A change in those totals is enforced at once. A failure is retried on the next sync.
     */
    private fun sendTimers(api: GuardApi) {
        try {
            val r = rules.report()
            val reply = api.reportTimers(TimersReport(r.day, r.usageMs, r.grants, r.grantedMs))
            val before = store.othersUsage
            store.othersUsage = reply
            if (before != reply) enforceCached()
        } catch (e: IOException) {
            Log.i(TAG, "Timer report failed, will retry: ${e.message}")
        }
    }

    /** The heartbeat interval from the last policy bundle, 5 minutes until one has arrived. */
    fun heartbeatIntervalMs(): Long = (store.loadBundle()?.heartbeatIntervalMs ?: DEFAULT_HEARTBEAT_MS).toLong().coerceIn(1_000, 3_600_000)

    /** Sends one heartbeat. Quiet when the server cannot be reached: the next one is on its way. */
    fun sendHeartbeat(battery: Pair<Int, Boolean>) {
        val p = store.pairing ?: return
        try {
            // A timeout the PIN ended is said again with each heartbeat for as long as the bundle still carries it.
            val dismissed = store.loadBundle()?.timeout?.id?.takeIf { it == store.timeoutDismissed }
            val heartbeat = Heartbeat(battery.first, battery.second, serial = hardwareSerial(), missing = missingGrants(), timeoutDismissed = dismissed)
            GuardServers.of(context)?.call(p.deviceToken) { it.sendHeartbeat(heartbeat) }
        } catch (e: IOException) {
            Log.d(TAG, "Heartbeat not sent: ${e.message}")
        }
    }

    /** The serial a Dock reads over adb. Null when Android will not say, which it only does to a Device Owner with the phone permission. */
    @SuppressLint("HardwareIds", "MissingPermission")
    private fun hardwareSerial(): String? = runCatching { Build.getSerial() }.getOrNull()?.takeIf { it.isNotBlank() && it != Build.UNKNOWN }

    /**
     * What only a Dock can grant and this Guard does not have: a device paired without one (the Guard app or the setup wizard)
     * lacks all three, and the Server has a Dock that sees it grant them.
     */
    private fun missingGrants(): List<Heartbeat.Missing>? {
        if (!owner.isOwner) return null
        return listOfNotNull(
            Heartbeat.Missing.USAGE_ACCESS.takeUnless { hasUsageAccess(context) },
            Heartbeat.Missing.SCREENSHOTS.takeUnless { ScreenshotService.isEnabled(context) },
            Heartbeat.Missing.BATTERY.takeUnless { context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true },
        )
    }

    /** Reports the timers now, for a grant that just started or ended. Quiet when the server cannot be reached. */
    @Synchronized
    fun reportTimersNow() {
        val p = store.pairing ?: return
        try {
            GuardServers.of(context)?.call(p.deviceToken) { sendTimers(it) }
        } catch (e: IOException) {
            Log.d(TAG, "Timers not sent: ${e.message}")
        }
    }

    /**
     * Asks the Server for the head of its chain of this device (an upload with no entries) and, if this Guard has not
     * written to that chain yet, carries on from it. Quietly does nothing when the Server cannot say (an older one).
     */
    private fun adoptHead(api: GuardApi) {
        try {
            val log = EventLog.get(context)
            if (!log.isFresh()) return
            val r = api.uploadLogs(emptyList())
            r.headHash?.let { log.adopt(LogHead(r.acceptedThroughSeq, it)) }
        } catch (e: IOException) {
            Log.i(TAG, "Could not read the Server's log head: ${e.message}")
        } catch (e: ApiException) {
            Log.i(TAG, "Could not read the Server's log head: ${e.status}")
        }
    }

    /** Sends queued log entries. A failure leaves them queued for the next sync and does not change the sync outcome. */
    private fun uploadLogs(api: GuardApi) {
        adoptHead(api) // Only does anything for a chain nothing was written to yet, such as after a switch whose first try failed.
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

    /** Enforces the last bundle the server sent, with the limits, schedules and grants on top, and the volume cap. Does nothing until the first policy has arrived. */
    fun enforceCached() = synchronized(enforceLock) {
        val bundle = store.loadBundle() ?: return@synchronized
        installedApps.list() // First, so new apps are seen by the rules and the Enforcer alike.
        val view = rules.view()
        val docked = isDocked(bundle)
        enforcer.enforce(effectivePolicy(bundle), view, docked, screenOn())
        volume.enforce()
        noteDocked(docked)
        TimeoutLock(context, store).apply()
        lastEnforced = view?.signature
        enforcedAt = System.currentTimeMillis()
    }

    /** When the last enforcement finished (wall clock ms), or 0. An app that opened before it is not checked against it. */
    @Volatile private var enforcedAt = 0L
    private val lastFlagged = HashMap<String, Long>()
    /** Not the lock `sync` holds while it waits on the network: the timer loop calls [checkOpened] and must not wait on a slow sync. */
    private val flagLock = Any()

    /**
     * An app came to the front at [openedAt]. If the policy or the rules say it must be blocked, it should have been hidden
     * or suspended and never able to open, so it is logged as tamper (`blocked_app_foreground`). An app that opened before the
     * block took hold is skipped ([openedAfterBlock]), and one app is logged at most once every [FLAG_COOLDOWN_MS].
     */
    fun checkOpened(pkg: String, openedAt: Long) = synchronized(flagLock) {
        val bundle = store.loadBundle() ?: return@synchronized
        // Nothing has been enforced yet (the service just started): events from before that say nothing.
        if (enforcedAt == 0L || !openedAfterBlock(openedAt, enforcedAt)) return@synchronized
        val last = lastFlagged[pkg]
        if (last != null && openedAt - last in 0 until FLAG_COOLDOWN_MS) return@synchronized
        val policy = effectivePolicy(bundle)
        val view = rules.view()
        val docked = isDocked(bundle)
        val screenOn = screenOn()
        val state = enforcer.desiredFor(pkg, policy, view, docked, screenOn) ?: return@synchronized
        if (state == Desired.ALLOWED) return@synchronized
        lastFlagged[pkg] = openedAt
        EventLog.record(
            context, "tamper", "kind" to "blocked_app_foreground", "package" to pkg,
            "reason" to blockReasonOf(policy, pkg, view, docked, screenOn), "state" to state.name.lowercase(),
        )
    }

    /**
     * Docked means the Server says an online Dock sees this tablet charging (`docked` in the bundle) and the tablet is charging
     * right now. The second part keeps a stale answer (a Server that cannot be reached) from outliving the charger.
     */
    private fun isDocked(bundle: PolicyBundle): Boolean = bundle.docked == true && charging()

    /** Whether the screen is on, which keeps the Play Store hidden while docked (it only updates in the background). */
    private fun screenOn(): Boolean = context.getSystemService(PowerManager::class.java).isInteractive

    private fun charging(): Boolean {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Writes a `docked` entry when the state changed since the last enforcement, so the log shows when the tablet counted as docked. */
    private fun noteDocked(docked: Boolean) {
        if (store.lastDocked == docked) return
        store.lastDocked = docked
        EventLog.record(context, "docked", "docked" to docked)
    }

    /**
     * The nightly rotation (spec: Docks, Dock authentication). The Dock hands over a new device token and the Server's
     * current address, its whole list of addresses ([servers], the first being [serverUrl]) and its public [key]. They are tried
     * against the Server first and only kept if it accepts them, so a wrong address can't lock the Guard out.
     *
     * A [key] from the Dock replaces the pinned one: ADB is a channel the Server did not choose, which is what makes it safe,
     * and it is how a tablet moves to another Server. The new Server must prove it holds the new key before anything is kept.
     * Without a key the Guard keeps what it has, and the Server must prove that one. Blocking. Starts with "OK" or "FAILED".
     */
    @Synchronized
    fun rotate(serverUrl: String, deviceToken: String, servers: List<String> = emptyList(), key: String? = null): String {
        val old = store.pairing ?: return "FAILED: not paired"
        val url = cleanAddress(serverUrl)
        val urls = cleanAddresses(listOf(url) + servers)
        val given = key?.trim()?.takeIf { it.isNotEmpty() }
        val set = GuardServers.fresh(context, urls, given ?: old.serverKey)
        try {
            set.call(deviceToken) { it.pullPolicy(null) }
        } catch (e: ApiException) {
            return "FAILED: the Server answered ${e.status} to the new token"
        } catch (e: ServerIdentityException) {
            val hint = if (given == null && old.serverKey != null) " (no --es key was given, so it was checked against the key this Guard has pinned)" else ""
            return "FAILED: the Server did not prove its identity (${e.message})$hint"
        } catch (e: IOException) {
            return "FAILED: could not reach the Server at ${urls.joinToString(" ")} (${e.message})"
        }
        val pinned = given ?: old.serverKey ?: set.trust.learned
        store.pairing = old.copy(serverUrl = urls.first(), deviceToken = deviceToken, serverKey = pinned, serverUrls = urls)
        // Each Server has its own chain of this Guard's log. One it already holds entries of is carried on from its head.
        if (urls.first() != old.serverUrl) runCatching { set.call(deviceToken) { adoptHead(it) } }
        EventLog.record(context, "token_rotated", "serverChanged" to (urls.first() != old.serverUrl))
        return "OK: token rotated"
    }

    /** Not the lock `sync` holds while it waits on the network: a limit that runs out must be enforced at once, even during a slow sync. */
    private val enforceLock = Any()

    /** What the rules said at the last enforcement. The timer loop only enforces again when this changes. */
    @Volatile var lastEnforced: Any? = null
        private set

    /** Grants the Guard the permissions it needs without asking anyone. Safe to call repeatedly. */
    fun grantOwnPermissions() {
        if (!owner.isOwner) return
        grant("android.permission.PACKAGE_USAGE_STATS") // Read app usage for the log.
        grant("android.permission.ACCESS_LOCAL_NETWORK")
        grant("android.permission.POST_NOTIFICATIONS") // The warning before a timeout.
        grant("android.permission.READ_PHONE_STATE") // The hardware serial in the heartbeat (see [hardwareSerial]).
        grant("android.permission.CAMERA") // The pairing scanner. Android may refuse this and ask on screen instead.
        grant("android.permission.WRITE_SECURE_SETTINGS") // Lets the Guard switch on its screenshot service (spec: Live tools).
        ScreenshotService.enable(context)?.let { Log.w(TAG, "Screenshot service not enabled: $it") }
        // After WRITE_SECURE_SETTINGS above. The Docks work over USB debugging, so it is kept on (see [usbDebuggingWanted]).
        if (usbDebuggingWanted(store.loadBundle())) UsbDebugging.keepOn(context)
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
