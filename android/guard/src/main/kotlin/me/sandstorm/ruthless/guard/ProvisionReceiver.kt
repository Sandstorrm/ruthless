package me.sandstorm.ruthless.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlin.concurrent.thread

private const val TAG = "GuardProvision"

/**
 * Manual provisioning (plan step 8), after `dpm set-device-owner`:
 *
 *     adb shell am broadcast -n me.sandstorm.ruthless.guard/.ProvisionReceiver \
 *         -a me.sandstorm.ruthless.guard.PROVISION --es server http://HOST:PORT --es token PAIRING_TOKEN
 *
 * Add `--es servers "URL1 URL2"` (the Server's whole address list, space separated, in the order to try) and `--es key BASE64`
 * (the Server's public key, to pin; schema/IDENTITY.md) when the Server has them. Add `--ez force true` to pair again on a
 * tablet that is already paired. The manifest requires the DUMP
 * permission, which adb's shell has and normal apps do not. The result text is printed by `am broadcast`.
 *
 * The Dock's nightly rotation sends `me.sandstorm.ruthless.guard.ROTATE` with `--es server` and `--es token` (the new device
 * token), and `--es servers` and `--es key` when it has them. A key from the Dock replaces the pinned one, see [GuardSync.rotate].
 */
class ProvisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val server = intent.getStringExtra("server")
        val token = intent.getStringExtra("token")
        val servers = parseServerList(intent.getStringExtra("servers"))
        val key = intent.getStringExtra("key")
        val force = intent.getBooleanExtra("force", false)
        val rotate = intent.action == ACTION_ROTATE
        val result = goAsync()
        thread {
            val message = try {
                if (rotate) rotate(context.applicationContext, server, token, servers, key) else provision(context.applicationContext, server, token, force, servers, key)
            } catch (e: Exception) {
                Log.w(TAG, "Pairing failed", e)
                "FAILED: ${e.message ?: e.javaClass.simpleName}"
            }
            Log.i(TAG, message)
            result.setResultData(message)
            result.finish()
        }
    }

    companion object {
        const val ACTION_ROTATE = "me.sandstorm.ruthless.guard.ROTATE"

        /** Blocking. Swaps the device token and Server address after the Server accepted them. Starts with "OK" or "FAILED". */
        fun rotate(context: Context, server: String?, token: String?, servers: List<String> = emptyList(), key: String? = null): String {
            if (server.isNullOrBlank() || token.isNullOrBlank()) return "FAILED: pass --es server URL and --es token DEVICE_TOKEN"
            val sync = GuardSync(context)
            val message = sync.rotate(server, token, servers, key)
            if (message.startsWith("OK")) GuardService.paired(context) // Reconnect the live channel with the new token.
            return message
        }

        /** Blocking. Pairs with the Server and starts the service. Also used by the QR scanner. Starts with "OK" or "FAILED". */
        fun provision(context: Context, server: String?, token: String?, force: Boolean, servers: List<String> = emptyList(), key: String? = null): String {
            if (server.isNullOrBlank() || token.isNullOrBlank()) return "FAILED: pass --es server URL and --es token PAIRING_TOKEN"
            if (!DeviceOwner(context).isOwner) return "FAILED: the Guard is not Device Owner yet"
            val sync = GuardSync(context)
            if (sync.pairing != null && !force) return "FAILED: already paired (add --ez force true to pair again)"
            sync.pair(server, token, servers, key)
            GuardService.paired(context)
            return "OK: paired as device ${sync.pairing?.deviceId}"
        }
    }
}
