package me.sandstorm.ruthless.guard

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.concurrent.thread

private const val TAG = "GuardSetupWizard"

/**
 * Android's setup wizard (tap the welcome screen six times, then scan the Server's Setup QR code) asks the app what
 * kind of management it wants. The Guard only ever runs as the Device Owner of a whole tablet.
 */
class GetProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allowed = intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
        if (allowed != null && DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE !in allowed) {
            Log.w(TAG, "Fully managed mode is not offered: $allowed")
            setResult(RESULT_CANCELED)
        } else {
            setResult(RESULT_OK, Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE))
        }
        finish()
    }
}

/**
 * The wizard's last step, once the Guard is the Device Owner: it hands over the admin extras bundle from the QR code,
 * which holds the Server address and a pairing token, so the Guard pairs itself here. Pairing needs the network, which
 * may not be quite ready yet, so it tries a few times. Whatever happens the result is OK after at most [WAIT_MS]: the
 * tablet is the Device Owner by now, and an unpaired Guard still offers "Scan pairing code" (or a Dock can pair it).
 */
class PolicyComplianceActivity : ComponentActivity() {
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Setting up the Guard") }
            }
        }
        val extras = intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java)
        val code = extras?.let { b -> pairingFromExtras { b.getString(it) } }
        if (code == null) {
            Log.i(TAG, "No pairing code in the extras bundle; leaving the Guard unpaired")
            return answer()
        }
        Handler(Looper.getMainLooper()).postDelayed(::answer, WAIT_MS)
        val context = applicationContext
        thread {
            for (attempt in 1..ATTEMPTS) {
                val message = try {
                    ProvisionReceiver.provision(context, code.server, code.token, force = false, servers = code.servers, key = code.key)
                } catch (e: Exception) {
                    "FAILED: ${e.message ?: e.javaClass.simpleName}"
                }
                Log.i(TAG, "Attempt $attempt: $message")
                if (message.startsWith("OK") || message.contains("already paired")) break
                Thread.sleep(RETRY_MS)
            }
            runOnUiThread(::answer)
        }
    }

    private fun answer() {
        if (answered) return
        answered = true
        setResult(RESULT_OK)
        finish()
    }

    private companion object {
        const val WAIT_MS = 25_000L
        const val ATTEMPTS = 6
        const val RETRY_MS = 4_000L
    }
}
