package me.sandstorm.ruthless.guard

import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import me.sandstorm.ruthless.core.api.GuardJson
import kotlinx.serialization.encodeToString
import me.sandstorm.ruthless.core.model.Command
import me.sandstorm.ruthless.core.model.CommandAck
import me.sandstorm.ruthless.core.model.LiveClientMessage
import me.sandstorm.ruthless.core.model.LiveMessage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

private const val TAG = "GuardLive"

/** `http://host:3010` becomes `ws://host:3010/v1/live`. */
fun liveUrl(serverUrl: String): String {
    val base = serverUrl.trim().trimEnd('/')
    val ws = when {
        base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
        base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
        else -> base
    }
    return "$ws/v1/live"
}

/**
 * The live channel to the server (`GET /v1/live`, a WebSocket). The server sends queued commands, and a policy change
 * is one of them (`sync_policy`). Each goes to [onCommand], which must not block (it runs on the socket's reader
 * thread), and its ack goes back through [sendAck]. [onSignal] runs whenever the connection opens, so the caller can
 * pull the policy and catch anything missed while it was down. The periodic sync stays as the fallback.
 */
class LiveChannel(private val store: GuardStore, private val onSignal: () -> Unit, private val onCommand: (Command) -> Unit) {
    // The 30 second ping notices a dead connection, such as the Wi-Fi dropping without a close.
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null

    /** Connects and suspends until the connection ends. Returns true if it opened first. Cancelling closes it. */
    suspend fun connectAndWait(): Boolean {
        val p = store.pairing ?: return false
        val ended = CompletableDeferred<Unit>()
        var opened = false
        val request = Request.Builder().url(liveUrl(p.serverUrl)).header("Authorization", "Bearer ${p.deviceToken}").build()
        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "Connected")
                opened = true
                onSignal() // Catch up on anything missed while disconnected.
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = try {
                    GuardJson.decodeFromString<LiveMessage>(text)
                } catch (e: IllegalArgumentException) {
                    return // A message type this Guard does not know.
                }
                onCommand(message.command)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "Closed: $code $reason")
                ended.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "Failed: ${response?.code ?: t.message}")
                ended.complete(Unit)
            }
        })
        socket = ws
        try {
            ended.await()
        } finally {
            ws.cancel()
            if (socket === ws) socket = null
        }
        return opened
    }

    /** Sends an ack over the open connection. False means it was not queued to go out, so the caller keeps it for the HTTP fallback. */
    fun sendAck(ack: CommandAck): Boolean =
        socket?.send(GuardJson.encodeToString(LiveClientMessage(LiveClientMessage.Type.ACK, ack))) ?: false

    /** Drops the current connection, if any. The caller's loop then reconnects. */
    fun drop() {
        socket?.cancel()
    }
}
