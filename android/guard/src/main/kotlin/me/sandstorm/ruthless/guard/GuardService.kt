package me.sandstorm.ruthless.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import me.sandstorm.ruthless.core.command.CommandResult
import me.sandstorm.ruthless.core.command.CommandRunner
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.model.AppParams
import me.sandstorm.ruthless.core.model.Command
import me.sandstorm.ruthless.core.model.CommandAck
import me.sandstorm.ruthless.core.model.GrantParams
import me.sandstorm.ruthless.core.model.GrantState
import me.sandstorm.ruthless.core.rules.BlockReason

private const val TAG = "GuardService"
private const val CHANNEL = "guard"
private const val NOTIFICATION_ID = 1
private const val SYNC_INTERVAL_MS = 5 * 60 * 1000L
private const val LIVE_RETRY_MIN_MS = 2_000L
private const val LIVE_RETRY_MAX_MS = 60_000L
/** How often the timer loop reads usage while the screen is on and when it is off. It also wakes at the moment a limit, grant or schedule ends. */
private const val TIMER_POLL_MS = 3_000L
private const val TIMER_IDLE_MS = 60_000L
/** The panel's progress bars follow usage: the Guard reports the day's usage this often while it is changing. */
private const val TIMERS_REPORT_MS = 30_000L
/** A grant can last at most a day. */
private const val MAX_GRANT_MINUTES = 24 * 60

/**
 * Foreground service that keeps the Guard alive. It enforces the cached policy straight away, then syncs with the
 * server every few minutes, whenever the network comes back and whenever the live channel says the policy changed, and re-enforces when apps are installed or removed.
 * [EventCollectors] writes the log; each sync uploads it.
 */
class GuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncNow = Channel<Unit>(Channel.CONFLATED)
    private val enforceNow = Channel<Unit>(Channel.CONFLATED)
    private val liveNow = Channel<Unit>(Channel.CONFLATED)
    private val overrideChanged = Channel<Unit>(Channel.CONFLATED)
    private val timerKick = Channel<Unit>(Channel.CONFLATED)
    private val heartbeatNow = Channel<Unit>(Channel.CONFLATED)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private lateinit var sync: GuardSync
    private lateinit var collectors: EventCollectors
    private lateinit var live: LiveChannel
    private lateinit var runner: CommandRunner
    private lateinit var updater: GuardUpdater
    private lateinit var timeout: TimeoutLock
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var started = false
    private val outage = OutageTracker { SystemClock.elapsedRealtime() }
    @Volatile private var capabilitiesDue = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (intent?.action == ACTION_INSTALLS_OVERRIDE) overrideChanged.trySend(Unit)
        if (intent?.action == ACTION_TIMEOUT_DISMISSED) heartbeatNow.trySend(Unit)
        if (started) {
            // Paired again: the open connection still carries the old device's token, so reconnect with the new one.
            if (intent?.action == ACTION_PAIRED) {
                live.drop()
                capabilitiesDue = true // The new device has not heard what this Guard can do.
            }
            syncNow.trySend(Unit) // e.g. just provisioned
            return START_STICKY
        }
        started = true
        // Why the process is running now and what power management says about it: a Guard that stops answering is easier to explain with this.
        EventLog.record(
            this, "service_started", "version" to BuildConfig.REPO_VERSION, "reason" to (intent?.getStringExtra(EXTRA_REASON) ?: if (intent == null) "restarted_by_system" else "other"),
            *PowerState.snapshot(applicationContext),
        )
        sync = GuardSync(applicationContext)
        val store = GuardStore(applicationContext)
        timeout = TimeoutLock(applicationContext, store)
        updater = GuardUpdater(applicationContext, store) { sync.enforceCached() }
        GuardUpdater.finishIfUpdated(applicationContext, store)
        val liveTools = LiveToolHandlers(applicationContext, store)
        runner = CommandRunner(
            store.ackLedger,
            mapOf(
                "sync_policy" to ::syncPolicy, "grant_app" to ::grantApp, "extend_grant" to ::extendGrant, "revoke_grant" to ::revokeGrant, "update_guard" to updater::stage,
                "screenshot" to liveTools::screenshot, "current_app" to liveTools::currentApp, "find_it" to liveTools::findIt,
            ),
            now = { GuardClock.now(applicationContext) },
        )
        live = LiveChannel(this, store, onSignal = { logLiveOpened(); syncNow.trySend(Unit) }, onCommand = { commands.trySend(it) })
        sync.grantOwnPermissions()
        ScreenshotService.onConnected = { capabilitiesDue = true; syncNow.trySend(Unit) } // `screenshot` is a capability only while the service is on.
        sync.volume.start()
        watchNetwork()
        collectors = EventCollectors(this).also {
            it.onPackagesChanged = { enforceNow.trySend(Unit) }
            // Docking: the Play Store and installs follow the charger, and the Server hears of it at once (a heartbeat of its own), so it can ask the Docks and the panel can show it.
            it.onPowerChanged = { enforceNow.trySend(Unit); heartbeatNow.trySend(Unit) }
            it.onScreenOn = { timerKick.trySend(Unit); scope.launch { timeout.apply(show = true) } } // A locked device opens on the timeout screen.
            it.onScreenChanged = { enforceNow.trySend(Unit) }
            it.onUsage = sync.rules::count
            it.onAppOpened = sync::checkOpened // A blocked app that gets to the front is logged as tamper.
            it.start()
        }
        scope.launch { runEnforceLoop() }
        scope.launch { runOverrideLoop() }
        scope.launch { runTimerLoop() }
        scope.launch { runHeartbeatLoop() }
        scope.launch { runSyncLoop() }
        scope.launch { runLiveLoop() }
        scope.launch { runCommandLoop() }
        WatchdogJobService.schedule(this)
        return START_STICKY
    }

    @OptIn(FlowPreview::class)
    private suspend fun runEnforceLoop() {
        sync.enforceCached() // Offline-first: enforce what we hold before talking to anyone.
        enforceNow.consumeAsFlow().debounce(1_000).collect { sync.enforceCached() }
    }

    /** Re-enforces when the PIN screen starts the "Block installs" override and again when it runs out, so the block comes back on time. */
    private suspend fun runOverrideLoop() {
        val store = GuardStore(applicationContext)
        while (scope.isActive) {
            overrideChanged.receive()
            while (scope.isActive) {
                sync.enforceCached()
                val left = store.installsOverrideUntil - SystemClock.elapsedRealtime()
                if (left <= 0) break
                // A new override while waiting restarts the wait; otherwise enforce again once this one ends.
                withTimeoutOrNull(left + 250) { overrideChanged.receive() }
            }
        }
    }

    /**
     * Counts foreground time and enforces the limits, schedules and grants. It reads usage every few seconds while the
     * screen is on, and also wakes at the exact moment the rules next change (a limit running out, a grant ending, a
     * window opening), so an app closes on time. It only enforces again when what the rules say has changed.
     */
    private suspend fun runTimerLoop() {
        val power = getSystemService(PowerManager::class.java)
        var previous: Map<String, BlockReason> = emptyMap()
        var lastReportAt = 0L
        var lastReported: Pair<String, Pair<Map<String, Long>, Map<String, Long>>>? = null
        while (scope.isActive) {
            try {
                collectors.pollUsage()
                sync.volume.enforce() // A backstop for the volume watchers.
                val snapshot = sync.rules.report()
                val nowElapsed = SystemClock.elapsedRealtime()
                val reported = snapshot.day to (snapshot.usageMs to snapshot.grantedMs)
                if (reported != lastReported && nowElapsed - lastReportAt >= TIMERS_REPORT_MS) {
                    lastReported = reported
                    lastReportAt = nowElapsed
                    scope.launch { sync.reportTimersNow() }
                }
                val view = sync.rules.view()
                if (view != null) {
                    if (view.signature != sync.lastEnforced) {
                        sync.enforceCached()
                        view.verdict.blocked.filter { (app, reason) -> previous[app] != reason && app !in view.granted }
                            .forEach { (app, reason) -> EventLog.record(this, "rule_blocked", "package" to app, "reason" to reason.name.lowercase()) }
                    }
                    previous = view.verdict.blocked
                }
                // A timeout starts and ends on time too, offline included.
                timeout.apply()
                val cap = if (power.isInteractive) TIMER_POLL_MS else TIMER_IDLE_MS
                val untilTimeout = timeout.phase().nextChangeAt?.let { it - GuardClock.now(applicationContext) } ?: cap
                val untilChange = minOf(view?.let { it.nextChangeAt - it.now } ?: cap, untilTimeout)
                withTimeoutOrNull((untilChange + 50).coerceIn(100, cap)) { timerKick.receive() }
            } catch (e: RuntimeException) {
                Log.e(TAG, "Timer loop failed", e)
                delay(TIMER_POLL_MS)
            }
        }
    }

    /**
     * Tells the Server the device is alive, with its battery, every `heartbeatIntervalMs` from the policy (Settings in the
     * panel, 1 second to 1 hour). It is a request of its own and not a log entry. A new interval takes effect within a second.
     * One also goes out at once when the charger goes in or out, so the Server and the panel see docking without waiting.
     */
    private suspend fun runHeartbeatLoop() {
        var lastSent = 0L
        var kicked = false
        while (scope.isActive) {
            val interval = sync.heartbeatIntervalMs()
            val now = SystemClock.elapsedRealtime()
            val due = lastSent + interval
            if (lastSent == 0L || now >= due || kicked) {
                kicked = false
                lastSent = now
                try {
                    sync.sendHeartbeat(collectors.battery())
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Heartbeat failed", e)
                }
            }
            val wait = (lastSent + interval - SystemClock.elapsedRealtime()).coerceIn(50, 1_000)
            kicked = withTimeoutOrNull(wait) { heartbeatNow.receive(); true } ?: false
        }
    }

    private suspend fun runSyncLoop() {
        var reportCapabilities = true
        while (scope.isActive) {
            collectors.tick() // Heartbeat first, so it goes up with this sync.
            ScreenshotService.enable(this) // Switches it back on if someone turned it off (needs the permission the Dock grants).
            if (capabilitiesDue) { capabilitiesDue = false; reportCapabilities = true }
            val outcome = sync.sync(reportCapabilities)
            Log.i(TAG, "Sync: $outcome")
            // Capabilities go up on connect, so send them again until a sync gets through.
            reportCapabilities = outcome !is SyncOutcome.Updated && outcome !is SyncOutcome.Unchanged
            withTimeoutOrNull(SYNC_INTERVAL_MS) { syncNow.receive() }
            delay(500)
        }
    }

    /** Keeps the live channel up. It reconnects with a growing pause, and at once when the network returns. */
    private suspend fun runLiveLoop() {
        var pauseMs = LIVE_RETRY_MIN_MS
        while (scope.isActive) {
            val end = live.connectAndWait()
            if (end.opened) {
                outage.dropped()
                EventLog.record(this, "live_closed", "upMs" to end.upMs, "code" to end.code, "reason" to end.reason, "error" to end.error)
                pauseMs = LIVE_RETRY_MIN_MS
            } else {
                // Only the first failed try of a stretch is written down; the rest are counted into live_opened.
                if (outage.failed()) EventLog.record(this, "live_failed", "error" to end.error, "httpCode" to end.httpCode)
                pauseMs = minOf(pauseMs * 2, LIVE_RETRY_MAX_MS)
            }
            withTimeoutOrNull(pauseMs) { liveNow.receive() }
        }
    }

    /** The channel opened: say how many tries it took and how long it was down. */
    private fun logLiveOpened() {
        val (failures, downMs) = outage.opened()
        EventLog.record(this, "live_opened", "afterFailures" to failures, "downMs" to downMs)
    }

    /** Runs queued commands one at a time, in the order the server sent them, and answers each. */
    private suspend fun runCommandLoop() {
        val ledger = GuardStore(applicationContext).ackLedger
        for (command in commands) {
            val repeat = ledger.find(command.id) != null // The server sent it again; answer without logging it twice.
            val ack = runner.handle(command)
            if (!repeat) EventLog.record(this, "command_ack", "commandId" to command.id, "type" to command.type, "status" to ack.status.value, "detail" to ack.detail)
            if (live.sendAck(ack)) ledger.markSent(ack.commandId)
            if (command.type == "update_guard" && ack.status == CommandAck.Status.DONE) updater.installStaged() // Ends this process, so only after the ack is out.
        }
    }

    /** `sync_policy`: pulls the policy now and says how it went. */
    private fun syncPolicy(@Suppress("UNUSED_PARAMETER") command: Command): CommandResult = when (val outcome = sync.sync(reportCapabilities = false)) {
        is SyncOutcome.Updated -> CommandResult.done("Policy updated to version ${outcome.bundleVersion}")
        SyncOutcome.Unchanged -> CommandResult.done("Policy already up to date")
        is SyncOutcome.Offline -> CommandResult.failed("Could not reach the server: ${outcome.reason}")
        SyncOutcome.Unauthorized -> CommandResult.failed("The server refused this device's token")
        SyncOutcome.NotPaired -> CommandResult.failed("Not paired")
    }

    private fun grantParams(command: Command): GrantParams? = try {
        command.params?.let { GuardJson.decodeFromJsonElement<GrantParams>(it) }?.takeIf { it.app.isNotBlank() && it.minutes in 1..MAX_GRANT_MINUTES }
    } catch (e: IllegalArgumentException) {
        null
    }

    /** `grant_app`: the app is accessible for the minutes given, from now, whatever blocks it. */
    private fun grantApp(command: Command): CommandResult {
        val p = grantParams(command) ?: return CommandResult.rejected("grant_app needs an app and minutes from 1 to $MAX_GRANT_MINUTES")
        grantChanged("start", sync.rules.startGrant(p.app, p.minutes), p.minutes)
        return CommandResult.done("${p.app} allowed for ${p.minutes} minutes")
    }

    /** `extend_grant`: adds minutes to a grant that is running. */
    private fun extendGrant(command: Command): CommandResult {
        val p = grantParams(command) ?: return CommandResult.rejected("extend_grant needs an app and minutes from 1 to $MAX_GRANT_MINUTES")
        val grant = sync.rules.extendGrant(p.app, p.minutes) ?: return CommandResult.failed("No grant is running for ${p.app}")
        grantChanged("extend", grant, p.minutes)
        return CommandResult.done("${p.app} extended by ${p.minutes} minutes")
    }

    /** `revoke_grant`: ends the grant now, and the app closes. Done even when none was running. */
    private fun revokeGrant(command: Command): CommandResult {
        val app = try {
            command.params?.let { GuardJson.decodeFromJsonElement<AppParams>(it) }?.app?.takeIf { it.isNotBlank() }
        } catch (e: IllegalArgumentException) {
            null
        } ?: return CommandResult.rejected("revoke_grant needs an app")
        val was = sync.rules.revokeGrant(app)
        if (was) grantChanged("revoke", GrantState(app, 0), 0)
        return CommandResult.done(if (was) "$app grant ended" else "No grant was running for $app")
    }

    /** Logs the change, enforces it right away, and tells the server what is running (after the ack, so it does not wait on the network). */
    private fun grantChanged(action: String, grant: GrantState, minutes: Int) {
        EventLog.record(this, "grant", "action" to action, "package" to grant.app, "minutes" to minutes, "endsAt" to grant.endsAt)
        sync.enforceCached()
        timerKick.trySend(Unit)
        scope.launch { sync.reportTimersNow() }
    }

    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                syncNow.trySend(Unit)
                live.drop() // The old connection may be dead without knowing it.
                liveNow.trySend(Unit)
            }
        }
        cm.registerDefaultNetworkCallback(cb)
        networkCallback = cb
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.service_channel), NotificationManager.IMPORTANCE_MIN),
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_guard)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_text))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        if (::collectors.isInitialized) collectors.stop()
        if (::sync.isInitialized) sync.volume.stop()
        ScreenshotService.onConnected = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Sent by the PIN screen after it sets or ends the install override. */
        const val ACTION_INSTALLS_OVERRIDE = "me.sandstorm.ruthless.guard.INSTALLS_OVERRIDE"

        fun notifyInstallsOverride(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java).setAction(ACTION_INSTALLS_OVERRIDE))
        }

        /** Sent by the timeout screen after its PIN ended one, so a heartbeat tells the Server now. */
        const val ACTION_TIMEOUT_DISMISSED = "me.sandstorm.ruthless.guard.TIMEOUT_DISMISSED"

        fun timeoutDismissed(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java).setAction(ACTION_TIMEOUT_DISMISSED))
        }

        /** Sent after the Guard pairs, so a running service reconnects its live channel under the new pairing. */
        const val ACTION_PAIRED = "me.sandstorm.ruthless.guard.PAIRED"

        /** Starts the service, or tells a running one that the pairing changed. */
        fun paired(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java).setAction(ACTION_PAIRED))
        }

        /** Why the service was started (`boot`, `package_replaced`, `watchdog`...), written into `service_started`. */
        const val EXTRA_REASON = "reason"

        /** Starts the service. A Device Owner may do this from the background. */
        fun start(context: Context, reason: String = "other") {
            context.startForegroundService(Intent(context, GuardService::class.java).putExtra(EXTRA_REASON, reason))
        }
    }
}
