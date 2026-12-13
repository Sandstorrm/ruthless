package me.sandstorm.ruthless.guard

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.sandstorm.ruthless.core.model.PinHash
import me.sandstorm.ruthless.core.model.TimeoutSettings
import me.sandstorm.ruthless.core.rules.TimeoutPhase

private const val MAX_PIN_LENGTH = 12

/**
 * The screen a device is locked on during a timeout: the message, the time left, the apps still usable, and the PIN that
 * ends it (the same one, with the same lockout, as the Guard's own panel). Back does nothing. It closes itself when the
 * timeout is over.
 */
class TimeoutActivity : ComponentActivity() {
    private lateinit var store: GuardStore
    private lateinit var lock: TimeoutLock
    private lateinit var gate: PinGate

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = GuardStore(this)
        lock = TimeoutLock(this, store)
        gate = PinGate({ store.pinLock }, { store.pinLock = it })
        setContent { GuardTheme { Screen() } }
    }

    override fun onResume() {
        super.onResume()
        // Started by the service this is already so; after Android rebuilt the screen it may not be.
        val locked = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        if (!locked && lock.phase() is TimeoutPhase.Locked && DeviceOwner(this).dpm.isLockTaskPermitted(packageName)) startLockTask()
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun boot() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

    private fun open(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        startActivity(intent, ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle())
    }

    private fun label(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrDefault(pkg)

    @Composable
    private fun Screen() {
        var tick by remember { mutableLongStateOf(now()) }
        var keypad by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { while (true) { delay(500); tick = now() } }
        val phase = remember(tick) { lock.phase() }
        if (phase !is TimeoutPhase.Locked) {
            LaunchedEffect(Unit) { lock.apply(); finishAndRemoveTask() }
        }
        BackHandler { keypad = false }
        val hash = remember(tick / 2_000) { store.loadBundle()?.pinHash }
        ExpressiveBackground {
            if (keypad && hash != null && phase is TimeoutPhase.Locked) Keypad(hash, phase.id, tick)
            else Locked(phase as? TimeoutPhase.Locked, tick, onPin = if (hash == null) null else ({ keypad = true }))
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun Locked(phase: TimeoutPhase.Locked?, tick: Long, onPin: (() -> Unit)?) {
        val c = MaterialTheme.colorScheme
        val settings = remember(tick / 2_000) { lock.settings() }
        val message = settings.message
        val apps = remember(tick / 5_000) { lock.apps() }
        val emergency = remember {
            packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) &&
                packageManager.resolveActivity(Intent(EMERGENCY_DIAL_ACTION), PackageManager.ResolveInfoFlags.of(0)) != null
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).widthIn(max = 420.dp).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Timeout", style = MaterialTheme.typography.displayLargeEmphasized.copy(fontWeight = FontWeight.Black), color = c.onPrimaryContainer)
                Text(message.ifBlank { getString(R.string.timeout_message) }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                val ends = phase?.endsAt
                Text(
                    if (ends == null) "Until a parent ends it." else "${countdown(ends - GuardClock.now(this@TimeoutActivity))} left",
                    style = if (ends == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.displaySmallEmphasized,
                    color = c.onSurfaceVariant,
                )
                for (pkg in apps) FilledTonalButton(onClick = { open(pkg) }) { Text(label(pkg)) }
                // Off unless the policy asks for it. Android's own emergency call on the device's lock screen is not ours to remove.
                if (emergency && settings.allow != TimeoutSettings.Allow.NONE) Button(onClick = { startActivity(Intent(EMERGENCY_DIAL_ACTION), ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle()) }) { Text("Emergency call") }
                if (onPin != null) TextButton(onClick = onPin) { Text("End it with the PIN") }
            }
        }
    }

    @Composable
    private fun Keypad(hash: PinHash, id: String, tick: Long) {
        val scope = rememberCoroutineScope()
        var entered by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var checking by remember { mutableStateOf(false) }
        var digits by remember { mutableStateOf(('0'..'9').shuffled()) }
        var position by remember { mutableStateOf(PadPosition.entries[store.padPosition.coerceIn(0, 2)]) }
        KeypadScreen(
            KeypadState(entered.length, digits, message, gate.remainingMs(tick, boot()), checking, position),
            onMove = { position = it; store.padPosition = it.ordinal },
            onDigit = { if (entered.length < MAX_PIN_LENGTH) entered += it; message = "" },
            onBackspace = { entered = entered.dropLast(1); message = "" },
            onSubmit = {
                if (entered.isNotEmpty() && !checking) {
                    val pin = entered
                    checking = true
                    scope.launch {
                        val result = withContext(Dispatchers.Default) { gate.attempt(pin, hash, now(), boot()) }
                        checking = false
                        when (result) {
                            PinResult.Correct -> {
                                EventLog.record(this@TimeoutActivity, "pin_attempt", "success" to true)
                                store.timeoutDismissed = id
                                EventLog.record(this@TimeoutActivity, "timeout_ended", "by" to "pin")
                                lock.release()
                                GuardService.timeoutDismissed(this@TimeoutActivity) // The Server hears of it at once.
                                finishAndRemoveTask()
                            }
                            is PinResult.Wrong -> {
                                EventLog.record(this@TimeoutActivity, "pin_attempt", "success" to false, "lockedMs" to result.lockedMs)
                                if (result.lockedMs == 0L) message = "Wrong PIN. ${result.triesLeft} ${if (result.triesLeft == 1) "try" else "tries"} left."
                                entered = ""
                                digits = ('0'..'9').shuffled()
                            }
                            is PinResult.Locked -> entered = ""
                        }
                    }
                }
            },
        )
    }
}
