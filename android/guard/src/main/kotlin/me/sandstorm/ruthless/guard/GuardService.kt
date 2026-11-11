package me.sandstorm.ruthless.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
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

private const val TAG = "GuardService"
private const val CHANNEL = "guard"
private const val NOTIFICATION_ID = 1
private const val SYNC_INTERVAL_MS = 5 * 60 * 1000L

/**
 * Foreground service that keeps the Guard alive. It enforces the cached policy straight away, then syncs with the
 * server every few minutes and whenever the network comes back, and re-enforces when apps are installed or removed.
 */
class GuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncNow = Channel<Unit>(Channel.CONFLATED)
    private val enforceNow = Channel<Unit>(Channel.CONFLATED)
    private lateinit var sync: GuardSync
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var started = false

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            enforceNow.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (started) {
            syncNow.trySend(Unit) // e.g. just provisioned
            return START_STICKY
        }
        started = true
        sync = GuardSync(applicationContext)
        sync.grantOwnPermissions()
        watchNetwork()
        registerReceiver(
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            },
        )
        scope.launch { runEnforceLoop() }
        scope.launch { runSyncLoop() }
        WatchdogJobService.schedule(this)
        return START_STICKY
    }

    @OptIn(FlowPreview::class)
    private suspend fun runEnforceLoop() {
        sync.enforceCached() // Offline-first: enforce what we hold before talking to anyone.
        enforceNow.consumeAsFlow().debounce(1_000).collect { sync.enforceCached() }
    }

    private suspend fun runSyncLoop() {
        var reportCapabilities = true
        while (scope.isActive) {
            val outcome = sync.sync(reportCapabilities)
            Log.i(TAG, "Sync: $outcome")
            // Capabilities go up on connect, so send them again until a sync gets through.
            reportCapabilities = outcome !is SyncOutcome.Updated && outcome !is SyncOutcome.Unchanged
            withTimeoutOrNull(SYNC_INTERVAL_MS) { syncNow.receive() }
            delay(500)
        }
    }

    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                syncNow.trySend(Unit)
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
        runCatching { unregisterReceiver(packageReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Starts the service. A Device Owner may do this from the background. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, GuardService::class.java))
        }
    }
}
