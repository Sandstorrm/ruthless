package me.sandstorm.ruthless.guard

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.TimeUnit
import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.sandstorm.ruthless.core.api.GuardApi
import me.sandstorm.ruthless.core.api.GuardJson
import me.sandstorm.ruthless.core.api.ServerIdentity
import me.sandstorm.ruthless.core.api.ServerIdentityException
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
 * What a live frame says, or null when it must be dropped. With a [key] (pinned, or what the address proved itself with) the
 * frame must be `<signature>\n<json>` signed for the connection whose upgrade request carried [nonce] (schema/IDENTITY.md); without
 * one the Server is an older one that sends plain JSON.
 */
fun acceptFrame(key: String?, nonce: String, text: String): String? = if (key == null) text else ServerIdentity.openFrame(key, nonce, text)

/** How one connection ended: whether it opened, for how long, and what Android or the server said. */
data class LiveEnd(val opened: Boolean, val upMs: Long, val code: Int?, val reason: String?, val error: String?, val httpCode: Int?)

/**
 * The live channel to the server (`GET /v1/live`, a WebSocket). The server sends queued commands, and a policy change
 * is one of them (`sync_policy`). Each goes to [onCommand], which must not block (it runs on the socket's reader
 * thread), and its ack goes back through [sendAck]. [onSignal] runs whenever the connection opens, so the caller can
 * pull the policy and catch anything missed while it was down. The periodic sync stays as the fallback.
 *
 * It tries the Server's addresses in order. Before the token goes to one, the address must pass the identity check (the hello
 * call), and with a key every frame the Server sends must be signed ([acceptFrame]).
 */
class LiveChannel(private val context: Context, private val store: GuardStore, private val onSignal: () -> Unit, private val onCommand: (Command) -> Unit) {
    // The 30 second ping notices a dead connection, such as the Wi-Fi dropping without a close.
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null

    /** Connects and suspends until the connection ends, and says how it went. Cancelling closes it. */
    suspend fun connectAndWait(): LiveEnd {
        val p = store.pairing ?: return LiveEnd(false, 0, null, null, "not paired", null)
        val servers = GuardServers.of(context) ?: return LiveEnd(false, 0, null, null, "not paired", null)
        val order = servers.order()
        var last = LiveEnd(false, 0, null, null, "no Server address", null)
        order.forEachIndexed { i, address ->
            val timeout = servers.connectTimeoutMs(i, order.size)
            val api = GuardApi(address, null, servers.trust, timeout)
            try {
                withContext(Dispatchers.IO) { api.verifyServer() } // No token goes to an address that has not proved itself.
            } catch (e: IOException) {
                servers.markFailed(address)
                if (e is ServerIdentityException) GuardServers.noteFailure(context, address, e.message)
                last = LiveEnd(false, 0, null, null, e.message ?: e.javaClass.simpleName, null)
                return@forEachIndexed
            }
            val end = open(address, p.deviceToken, api.expectedKey, timeout)
            if (end.opened) {
                servers.markWorked(address)
                GuardServers.noteWorked(address)
                return end
            }
            // The Server answering with a status (a refused token) is an answer; another address would only say the same.
            if (end.httpCode != null) return end
            servers.markFailed(address)
            last = end
        }
        return last
    }

    private suspend fun open(address: String, token: String, key: String?, connectTimeoutMs: Int): LiveEnd {
        val ended = CompletableDeferred<Unit>()
        var opened = false
        var openedAt = 0L
        var endCode: Int? = null
        var endReason: String? = null
        var endError: String? = null
        var endHttp: Int? = null
        var badFrame = false
        val nonce = ServerIdentity.newNonce()
        val request = Request.Builder().url(liveUrl(address)).header("Authorization", "Bearer $token").header(ServerIdentity.NONCE_HEADER, nonce).build()
        val ws = client.newBuilder().connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS).build().newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "Connected")
                opened = true
                openedAt = SystemClock.elapsedRealtime()
                onSignal() // Catch up on anything missed while disconnected.
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = acceptFrame(key, nonce, text)
                if (json == null) {
                    // Not from the Server this Guard trusts: drop it and the connection with it.
                    badFrame = true
                    GuardServers.noteFailure(context, address, "A live frame was not signed by the Server")
                    webSocket.cancel()
                    return
                }
                val message = try {
                    GuardJson.decodeFromString<LiveMessage>(json)
                } catch (e: IllegalArgumentException) {
                    return // A message type this Guard does not know.
                }
                onCommand(message.command)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // What the server said, kept for the log; onClosed fires next and ends the wait.
                endCode = code
                endReason = reason.ifEmpty { null }
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "Closed: $code $reason")
                endCode = endCode ?: code
                if (endReason == null) endReason = reason.ifEmpty { null }
                ended.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "Failed: ${response?.code ?: t.message}")
                endError = if (badFrame) "A live frame was not signed by the Server" else t.message ?: t.javaClass.simpleName
                endHttp = response?.code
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
        val upMs = if (opened) SystemClock.elapsedRealtime() - openedAt else 0L
        return LiveEnd(opened, upMs, endCode, endReason, endError, endHttp)
    }

    /** Sends an ack over the open connection. False means it was not queued to go out, so the caller keeps it for the HTTP fallback. */
    fun sendAck(ack: CommandAck): Boolean =
        socket?.send(GuardJson.encodeToString(LiveClientMessage(LiveClientMessage.Type.ACK, ack))) ?: false

    /** Drops the current connection, if any. The caller's loop then reconnects. */
    fun drop() {
        socket?.cancel()
    }
}
