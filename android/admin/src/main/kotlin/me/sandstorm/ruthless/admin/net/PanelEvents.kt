package me.sandstorm.ruthless.admin.net

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The panel's server-sent event stream (`GET /api/admin/events`): the Server says `changed` whenever something the panel
 * shows changed. Screens collect [changes] and read their data again. [run] reads the stream and reconnects every 2 s
 * until its coroutine is cancelled.
 */
class PanelEvents(private val session: Session) {
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _connected = MutableStateFlow(false)

    val changes: SharedFlow<Unit> = _changes
    val connected: StateFlow<Boolean> = _connected

    suspend fun run() {
        while (currentCoroutineContext().isActive) {
            try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Server away or the stream dropped: try again below.
            } catch (_: IllegalArgumentException) {
                // A Server URL that is not a URL.
            }
            _connected.value = false
            delay(2_000)
        }
    }

    private suspend fun read() = withContext(Dispatchers.IO) {
        val token = session.token ?: return@withContext
        val req = Request.Builder().url(session.serverUrl + "/api/admin/events").header("Authorization", "Bearer $token").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 401) {
                session.signOut()
                return@use
            }
            if (!res.isSuccessful) return@use
            _connected.value = true
            val source = res.body!!.source()
            while (isActive) {
                val line = source.readUtf8Line() ?: break
                if (line == "event: changed") _changes.tryEmit(Unit)
            }
        }
    }
}
