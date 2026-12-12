package me.sandstorm.ruthless.guard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

private const val TAG = "GuardCollectors"

/** How often the maintenance checks run (clock, Android users, usage poll). The heartbeat to the server has its own, configurable interval. */
const val MAINTENANCE_INTERVAL_MS = 5 * 60 * 1000L

/** A wall-clock jump bigger than this between two checks counts as someone setting the clock. */
private const val CLOCK_JUMP_MS = 2 * 60 * 1000L
/** Sessions shorter than this are not worth an entry. */
private const val MIN_SESSION_MS = 1_000L

/** How long after a power broadcast the broadcast outranks the battery reading. */
private const val POWER_HINT_MS = 5_000L

/**
 * Watches the tablet and writes what it sees to the [EventLog]: screen, charging, installs, network, app usage,
 * heartbeats and the tamper signs the Guard can detect itself (schema/LOGS.md). Started and stopped by the service.
 * Everything here logs and carries on: nothing may throw into the service.
 */
class EventCollectors(private val context: Context) {
    private val store = GuardStore(context)
    private val owner = DeviceOwner(context)
    private val handler = Handler(Looper.getMainLooper())
    private val registered = ArrayList<BroadcastReceiver>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var adbObserver: ContentObserver? = null
    private var lastNetwork: Pair<Boolean, String>? = null
    private var online = false

    /** Called whenever a broadcast says packages changed, so the service can re-enforce. */
    var onPackagesChanged: () -> Unit = {}

    /** Called when the screen turns on, so the timer loop stops waiting. */
    var onScreenOn: () -> Unit = {}

    /** The screen went on or off: the Play Store is hidden while it is on, even docked, so enforcement has to run. */
    var onScreenChanged: () -> Unit = {}

    /** Called with every batch of foreground usage that [pollUsage] reads, before the poll position moves on. The timers count from it. */
    var onUsage: (UsageSnapshot) -> Unit = {}
    /** An app came to the front (not another screen of the one already there): package and event time, wall clock ms. Read from the same usage events as the log, so it is a few seconds late at most. */
    var onAppOpened: (String, Long) -> Unit = { _, _ -> }
    /** Plugged in or unplugged: the docked state may have changed. */
    var onPowerChanged: () -> Unit = {}

    private fun record(type: String, vararg data: Pair<String, Any?>) = EventLog.record(context, type, *data)
    private fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun start() {
        recordStartup()
        register(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF) { intent ->
            record(if (intent.action == Intent.ACTION_SCREEN_ON) "screen_on" else "screen_off")
            if (intent.action == Intent.ACTION_SCREEN_ON) onScreenOn()
            onScreenChanged()
        }
        // Doze and power saving decide whether a background process keeps its network while the screen is off.
        register(android.os.PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED) {
            record("doze_changed", "idle" to context.getSystemService(android.os.PowerManager::class.java).isDeviceIdleMode)
        }
        register(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
            record("power_save_changed", "on" to context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode)
        }
        register(Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED) { intent ->
            val battery = batteryState()
            record(
                if (intent.action == Intent.ACTION_POWER_CONNECTED) "charging_start" else "charging_stop",
                "batteryPercent" to battery.percent, "plugged" to battery.plugged,
            )
            // The sticky battery reading can lag a moment behind this broadcast, so for a few seconds trust the broadcast itself.
            powerHint = (intent.action == Intent.ACTION_POWER_CONNECTED) to SystemClock.elapsedRealtime()
            onPowerChanged()
        }
        register(Intent.ACTION_TIME_CHANGED) { checkClock() }
        registerPackages()
        watchNetwork()
        watchUsbDebugging()
    }

    fun stop() {
        registered.forEach { runCatching { context.unregisterReceiver(it) } }
        registered.clear()
        networkCallback?.let { runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        adbObserver?.let { context.contentResolver.unregisterContentObserver(it) }
    }

    /** Runs on every pass of the service loop: the checks that have no broadcast to hang off. The heartbeat is not here and is not logged. */
    fun tick() {
        val now = SystemClock.elapsedRealtime()
        val last = store.lastMaintenanceElapsed
        if (last < 0 || now < last || now - last >= MAINTENANCE_INTERVAL_MS - 30_000) {
            checkClock()
            checkUsers()
            pollUsage()
            store.lastMaintenanceElapsed = now
        }
    }

    /** Battery percent (-1 when unknown) and whether it is charging, for the heartbeat. */
    fun battery(): Pair<Int, Boolean> = batteryState().let { s ->
        val hint = powerHint?.takeIf { SystemClock.elapsedRealtime() - it.second < POWER_HINT_MS }
        s.percent to (hint?.first ?: s.charging)
    }

    /** Whether the last power broadcast was a connect, and when it came. */
    @Volatile private var powerHint: Pair<Boolean, Long>? = null

    /** Boot entry, and the tamper checks that compare this start with the last one. */
    private fun recordStartup() {
        val boot = bootCount()
        val lastBoot = store.lastBootCount
        if (boot != lastBoot) {
            if (lastBoot >= 0 && boot - lastBoot > 1) record("tamper", "kind" to "boots_without_guard", "missed" to (boot - lastBoot - 1))
            record("boot", "bootCount" to boot)
            store.lastBootCount = boot
        } else {
            val last = store.lastMaintenanceElapsed
            val gap = SystemClock.elapsedRealtime() - last
            if (last >= 0 && gap > 3 * MAINTENANCE_INTERVAL_MS) record("tamper", "kind" to "guard_gap", "gapMs" to gap)
        }
        if (store.usageCursor < 0) store.usageCursor = System.currentTimeMillis()
    }

    private fun register(vararg actions: String, onEvent: (Intent) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                try { onEvent(intent) } catch (e: RuntimeException) { Log.e(TAG, "Collector failed on ${intent.action}", e) }
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply { actions.forEach(::addAction) })
        registered.add(receiver)
    }

    private fun registerPackages() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                try {
                    val pkg = intent.data?.schemeSpecificPart
                    val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    if (pkg != null && pkg != context.packageName) when (intent.action) {
                        Intent.ACTION_PACKAGE_ADDED -> record("app_installed", "package" to pkg, "replaced" to replacing)
                        // Hiding an app also announces a removal, but keeps its data. Only a real uninstall removes the data.
                        Intent.ACTION_PACKAGE_REMOVED ->
                            if (!replacing && intent.getBooleanExtra(Intent.EXTRA_DATA_REMOVED, false)) record("app_removed", "package" to pkg)
                    }
                } catch (e: RuntimeException) {
                    Log.e(TAG, "Package collector failed", e)
                }
                onPackagesChanged()
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        })
        registered.add(receiver)
    }

    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = null

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                current = network
                changed(true, transportOf(caps))
            }

            // A network that was already replaced as the default is not a disconnect.
            override fun onLost(network: Network) {
                if (network == current) changed(false, "none")
            }

            private fun changed(connected: Boolean, transport: String) {
                online = connected
                val state = connected to transport
                if (state == lastNetwork) return
                lastNetwork = state
                record("network_changed", "connected" to connected, "transport" to transport)
            }
        }
        cm.registerDefaultNetworkCallback(cb)
        networkCallback = cb
    }

    private fun transportOf(caps: NetworkCapabilities) = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
        else -> "other"
    }

    /**
     * USB debugging is allowed unless the policy says otherwise (schema: `allowUsbDebugging`), and while it is allowed
     * the Guard keeps it on, switching it back on if someone turns it off. Only a forbidden switch-on is tamper.
     */
    private fun watchUsbDebugging() {
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                val enabled = UsbDebugging.isOn(context)
                val bundle = store.loadBundle()
                if (usbDebuggingWanted(bundle)) {
                    if (!enabled) UsbDebugging.keepOn(context)
                } else if (bundle != null) {
                    record("tamper", "kind" to "usb_debugging_changed", "enabled" to enabled)
                }
            }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, observer)
        adbObserver = observer
    }

    /** Wall clock minus uptime stays put unless the clock is set. Only compared within one boot. */
    private fun checkClock() {
        val boot = bootCount()
        val offset = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (store.clockOffsetBoot == boot && store.clockOffset != Long.MIN_VALUE) {
            val delta = offset - store.clockOffset
            if (kotlin.math.abs(delta) > CLOCK_JUMP_MS) record("tamper", "kind" to "time_changed", "deltaMs" to delta)
        }
        store.clockOffset = offset
        store.clockOffsetBoot = boot
    }

    private fun checkUsers() {
        if (!owner.isOwner) return
        val count = owner.dpm.getSecondaryUsers(owner.admin).size + 1
        val previous = store.lastUserCount
        if (previous >= 0 && previous != count) record("tamper", "kind" to "user_count_changed", "count" to count, "previous" to previous)
        store.lastUserCount = count
    }

    /** True when the Guard may read usage stats. A Dock allows it; the Device Owner cannot give it to itself. */
    private fun usageAllowed(): Boolean = hasUsageAccess(context)

    /**
     * Reads foreground events since the last poll, writes one `app_usage` entry per finished session and hands the
     * batch to [onUsage]. Called by the heartbeat and by the timer loop, which polls far more often while an app is in use.
     */
    @Synchronized fun pollUsage() {
        if (!usageAllowed()) {
            Log.w(TAG, "No usage access, app usage is not being logged")
            return
        }
        val now = System.currentTimeMillis()
        val from = store.usageCursor.takeIf { it >= 0 } ?: now
        val tracker = SessionTracker(store.openUsage)
        val sessions = ArrayList<UsageSession>()
        val opened = ArrayList<Pair<String, Long>>()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, now)
        val e = UsageEvents.Event()
        var newest = from
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageKind.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageKind.PAUSED
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageKind.SCREEN_OFF
                UsageEvents.Event.DEVICE_SHUTDOWN -> UsageKind.SHUTDOWN
                else -> null
            } ?: continue
            if (e.timeStamp > newest) newest = e.timeStamp
            val pkg = e.packageName ?: ""
            if (kind == UsageKind.RESUMED && pkg.isNotEmpty() && tracker.open?.pkg != pkg) opened += pkg to e.timeStamp
            sessions += tracker.feed(UsageEvent(pkg, kind, e.timeStamp))
        }
        sessions += tracker.settle(now)
        for (s in sessions) {
            if (s.durationMs < MIN_SESSION_MS) continue
            record("app_usage", "package" to s.pkg, "startTs" to s.start, "endTs" to s.end, "durationMs" to s.durationMs)
        }
        try {
            onUsage(UsageSnapshot(sessions, tracker.open, now))
        } catch (e: RuntimeException) {
            Log.e(TAG, "Counting usage failed", e)
        }
        store.openUsage = tracker.open
        store.usageCursor = newest + 1
        for ((pkg, at) in opened) {
            try {
                onAppOpened(pkg, at)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Checking $pkg failed", e)
            }
        }
    }

    private class BatteryState(val percent: Int, val charging: Boolean, val plugged: String)

    private fun batteryState(): BatteryState {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = when (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            0 -> "none"
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
            else -> "other"
        }
        return BatteryState(if (level >= 0 && scale > 0) level * 100 / scale else -1, plugged != "none", plugged)
    }
}

/** Whether the Guard may read usage stats, which only the shell (a Dock) can allow. */
fun hasUsageAccess(context: Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java)
    return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
}
