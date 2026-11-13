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
 * Add `--ez force true` to pair again on a tablet that is already paired. The manifest requires the DUMP
 * permission, which adb's shell has and normal apps do not. The result text is printed by `am broadcast`.
 */
class ProvisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val server = intent.getStringExtra("server")
        val token = intent.getStringExtra("token")
        val force = intent.getBooleanExtra("force", false)
        val result = goAsync()
        thread {
            val message = try {
                provision(context.applicationContext, server, token, force)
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
        /** Blocking. Pairs with the Server and starts the service. Also used by the QR scanner. Starts with "OK" or "FAILED". */
        fun provision(context: Context, server: String?, token: String?, force: Boolean): String {
            if (server.isNullOrBlank() || token.isNullOrBlank()) return "FAILED: pass --es server URL and --es token PAIRING_TOKEN"
            if (!DeviceOwner(context).isOwner) return "FAILED: the Guard is not Device Owner yet"
            val sync = GuardSync(context)
            if (sync.pairing != null && !force) return "FAILED: already paired (add --ez force true to pair again)"
            sync.pair(server, token)
            GuardService.paired(context)
            return "OK: paired as device ${sync.pairing?.deviceId}"
        }
    }
}
