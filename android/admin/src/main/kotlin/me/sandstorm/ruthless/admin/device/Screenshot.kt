package me.sandstorm.ruthless.admin.device

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.net.Session
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * `POST /api/admin/devices/:id/screenshot` answers with a JPEG, which `AdminClient` (JSON only) cannot carry, so this
 * makes the call itself with the same Server URL and token. A 401 signs the app out, like the client does. The Server
 * waits for the tablet up to 12 seconds, so the read timeout is longer than that.
 */
internal object Screenshot {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    /** The tablet's screen as a picture. Throws [AdminApiException] with the Server's `error`, `message` and `detail` in its body. */
    suspend fun take(session: Session, deviceId: String): ImageBitmap = withContext(Dispatchers.IO) {
        val base = session.serverUrl
        if (base.isEmpty()) throw IOException("No Server URL")
        val req = Request.Builder().url("$base/api/admin/devices/$deviceId/screenshot").post("".toRequestBody())
            .apply { session.token?.let { header("Authorization", "Bearer $it") } }.build()
        val bytes = http.newCall(req).execute().use { res ->
            val data = res.body?.bytes() ?: ByteArray(0)
            if (res.code == 401) session.signOut()
            if (!res.isSuccessful) {
                val text = data.decodeToString()
                val code = runCatching { (AdminJson.parseToJsonElement(text) as? JsonObject)?.get("error")?.jsonPrimitive?.contentOrNull }.getOrNull()
                throw AdminApiException(res.code, code, text)
            }
            data
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: throw IOException("The picture could not be read")
    }
}
