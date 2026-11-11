package me.sandstorm.ruthless.guard

import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import me.sandstorm.ruthless.core.api.GuardJson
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
 * The live channel to the server (`GET /v1/live`, a WebSocket). The server says when the policy changed; [onSignal] runs
 * then, and whenever the connection opens, so the caller can pull the policy straight away. The channel carries no
 * policy itself, and the periodic sync stays as the fallback for when it is down.
 */
class LiveChannel(private val store: GuardStore, private val onSignal: () -> Unit) {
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
                if (message.type == LiveMessage.Type.POLICY_CHANGED) onSignal()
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

    /** Drops the current connection, if any. The caller's loop then reconnects. */
    fun drop() {
        socket?.cancel()
    }
}
