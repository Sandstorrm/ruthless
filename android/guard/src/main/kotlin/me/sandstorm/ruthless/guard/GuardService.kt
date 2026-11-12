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
import me.sandstorm.ruthless.core.command.CommandResult
import me.sandstorm.ruthless.core.command.CommandRunner
import me.sandstorm.ruthless.core.model.Command

private const val TAG = "GuardService"
private const val CHANNEL = "guard"
private const val NOTIFICATION_ID = 1
private const val SYNC_INTERVAL_MS = 5 * 60 * 1000L
private const val LIVE_RETRY_MIN_MS = 2_000L
private const val LIVE_RETRY_MAX_MS = 60_000L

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
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private lateinit var sync: GuardSync
    private lateinit var collectors: EventCollectors
    private lateinit var live: LiveChannel
    private lateinit var runner: CommandRunner
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (intent?.action == ACTION_INSTALLS_OVERRIDE) overrideChanged.trySend(Unit)
        if (started) {
            syncNow.trySend(Unit) // e.g. just provisioned
            return START_STICKY
        }
        started = true
        sync = GuardSync(applicationContext)
        val store = GuardStore(applicationContext)
        runner = CommandRunner(store.ackLedger, mapOf("sync_policy" to ::syncPolicy))
        live = LiveChannel(store, onSignal = { syncNow.trySend(Unit) }, onCommand = { commands.trySend(it) })
        sync.grantOwnPermissions()
        watchNetwork()
        collectors = EventCollectors(this).also {
            it.onPackagesChanged = { enforceNow.trySend(Unit) }
            it.start()
        }
        scope.launch { runEnforceLoop() }
        scope.launch { runOverrideLoop() }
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

    private suspend fun runSyncLoop() {
        var reportCapabilities = true
        while (scope.isActive) {
            collectors.tick() // Heartbeat first, so it goes up with this sync.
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
            pauseMs = if (live.connectAndWait()) LIVE_RETRY_MIN_MS else minOf(pauseMs * 2, LIVE_RETRY_MAX_MS)
            withTimeoutOrNull(pauseMs) { liveNow.receive() }
        }
    }

    /** Runs queued commands one at a time, in the order the server sent them, and answers each. */
    private suspend fun runCommandLoop() {
        val ledger = GuardStore(applicationContext).ackLedger
        for (command in commands) {
            val repeat = ledger.find(command.id) != null // The server sent it again; answer without logging it twice.
            val ack = runner.handle(command)
            if (!repeat) EventLog.record(this, "command_ack", "commandId" to command.id, "type" to command.type, "status" to ack.status.value, "detail" to ack.detail)
            if (live.sendAck(ack)) ledger.markSent(ack.commandId)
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
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_text))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        if (::collectors.isInitialized) collectors.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Sent by the PIN screen after it sets or ends the install override. */
        const val ACTION_INSTALLS_OVERRIDE = "me.sandstorm.ruthless.guard.INSTALLS_OVERRIDE"

        fun notifyInstallsOverride(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java).setAction(ACTION_INSTALLS_OVERRIDE))
        }

        /** Starts the service. A Device Owner may do this from the background. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java))
        }
    }
}
