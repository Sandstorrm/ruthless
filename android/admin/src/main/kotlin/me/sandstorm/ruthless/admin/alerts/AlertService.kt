package me.sandstorm.ruthless.admin.alerts

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.sandstorm.ruthless.admin.AdminApp
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.net.Session
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Holds a connection to the Server's alert stream (`GET /api/admin/alerts/stream`) and raises a notification for each alert,
 * because the system has no push service to lean on (the project is local-only, no FCM). A foreground service of the special
 * use type, so Android keeps it and its network alive; its own notification is quiet and low priority.
 *
 * It runs only while signed in and switched on: it watches the [Session] and the main switch itself and stops when either
 * goes (sign out, the card's switch). The stream is read with OkHttp and reconnects with a growing wait (2 s to a minute, and at
 * once when the network comes back), resuming with `Last-Event-ID` from the last alert seen so none is missed or shown twice.
 */
class AlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // The Server sends a comment line every 20 s, so a minute of silence means the connection is dead.
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wake.trySend(Unit) // Cut the wait: the network is back.
        }
    }
    private val app get() = application as AdminApp
    private lateinit var settings: AlertSettings

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = AlertSettings.of(this)
        AlertNotifier.ensureChannels(this)
        // Android wants this within seconds of the start, before anything else.
        AlertConnection.set(AlertLink.Connecting)
        startForeground(
            AlertNotifier.SERVICE_NOTIFICATION_ID,
            AlertNotifier.serviceNotification(this, AlertConnection.describe(AlertConnection.state.value)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        scope.launch {
            // Follow the sign-in and the switch: stop when either goes, restart the stream when the Server or the token changes.
            combine(app.session.state, settings.enabled) { s, e -> if (e && s.signedIn) s else null }.collectLatest { s ->
                if (s == null) {
                    stopSelf()
                } else {
                    stream(s.serverUrl, requireNotNull(s.token))
                }
            }
        }
        scope.launch {
            AlertConnection.state.collectLatest { st ->
                getSystemService(NotificationManager::class.java).notify(AlertNotifier.SERVICE_NOTIFICATION_ID, AlertNotifier.serviceNotification(this@AlertService, AlertConnection.describe(st)))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        AlertConnection.set(AlertLink.Off)
        super.onDestroy()
    }

    /** Reads the stream until cancelled, reconnecting after each failure. */
    private suspend fun stream(serverUrl: String, token: String) {
        val backoff = Backoff()
        while (currentCoroutineContext().isActive) {
            AlertConnection.set(AlertLink.Connecting)
            try {
                readOnce(serverUrl, token, backoff)
                AlertConnection.set(AlertLink.Waiting, "the stream ended")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                AlertConnection.set(AlertLink.Waiting, e.message)
            } catch (_: IllegalArgumentException) {
                AlertConnection.set(AlertLink.Waiting, "the Server address is not valid")
            }
            withTimeoutOrNull(Backoff.jittered(backoff.next(), Random.nextDouble())) { wake.receive() }
        }
    }

    private suspend fun readOnce(serverUrl: String, token: String, backoff: Backoff) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$serverUrl/api/admin/alerts/stream")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .apply { AlertResume.lastEventId(settings.lastAlertId)?.let { header("Last-Event-ID", it) } }
            .build()
        val call = http.newCall(req)
        // Reading blocks, so cancelling the coroutine has to cancel the call.
        val cancelOnStop = coroutineContext.job.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { res ->
                if (res.code == 401) {
                    app.session.signOut() // The token is no good; signing out also stops this service.
                    return@use
                }
                if (!res.isSuccessful) throw IOException("the Server answered HTTP ${res.code}")
                val source = res.body!!.source()
                val parser = SseParser()
                while (isActive) {
                    val line = source.readUtf8Line() ?: break
                    parser.line(line)?.let { handle(it, backoff) }
                }
            }
        } finally {
            cancelOnStop.dispose()
        }
    }

    private fun handle(event: SseEvent, backoff: Backoff) {
        when (event.event) {
            "hello" -> {
                // Connected: the wait starts over, and with nothing stored "now" is where the Server is.
                backoff.reset()
                AlertConnection.set(AlertLink.Connected)
                val latest = runCatching { AdminJson.parseToJsonElement(event.data) }.getOrNull()
                    ?.let { (it as? kotlinx.serialization.json.JsonObject)?.get("latestId") as? kotlinx.serialization.json.JsonPrimitive }
                    ?.content?.toLongOrNull()
                if (latest != null) settings.lastAlertId = AlertResume.afterHello(settings.lastAlertId, latest)
            }
            "alert" -> {
                val alert = runCatching { AdminJson.decodeFromString(AlertDto.serializer(), event.data) }.getOrNull() ?: return
                if (!AlertResume.isNew(settings.lastAlertId, alert.id)) return
                settings.lastAlertId = alert.id
                AlertNotifications.specFor(alert) { settings.isCategoryOn(it) }?.let { AlertNotifier.post(this, it) }
            }
        }
    }
}
