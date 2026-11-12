package me.sandstorm.ruthless.guard

import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.core.model.PinHash
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.policy.mergePolicy

private const val MAX_PIN_LENGTH = 12

/** Swipe out: the keypad leaves while the PIN is checked. Swipe in: the home page arrives once it passed. Back is one long swipe. */
private const val SWIPE_OUT_MS = 240
private const val SWIPE_IN_MS = 300
private const val SWIPE_BACK_MS = 460
private const val DRIFT_MS = 1_500
private const val DRIFT_DISTANCE = 0.3f

/** After a swipe lands the shapes hold their shifted place this long, then ease back to normal. Same for lock and unlock. */
private const val SETTLE_HOLD_MS = 1_200L
private const val SETTLE_MS = 900
private val Standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private val Accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private val Decelerate = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * The offline PIN panel (spec: Offline PIN panel). Opening the Guard shows a shuffled keypad. The PIN is checked
 * against the hash the server sent, so it works with the tablet offline. A correct PIN opens a small screen with the
 * 5 minute "Block installs" override. Wrong PINs lock the panel out (see [PinGate]) and every attempt is logged.
 * The screens are in PinScreens.kt.
 *
 * The two pages ride one swipe position, [pos]: 0 is the keypad, 1 is both pages off screen, 2 is the home page. Pressing
 * OK slides the keypad out at once and checks the PIN meanwhile. A correct PIN carries on to the home page, so it reads as
 * one long swipe; a wrong one slides the keypad back.
 */
class MainActivity : ComponentActivity() {
    private lateinit var store: GuardStore
    private lateinit var gate: PinGate
    private val pos = Animatable(0f)

    /** Extra background travel while the PIN is still being checked, so the shapes keep moving and the swipe feels long. */
    private val drift = Animatable(0f)

    /** Where the background rests, in pages: 0 on the lock page, 1 (plus the drift) on the home page. Moves only in [settleRest]. */
    private val rest = Animatable(0f)
    private var unlocked by mutableStateOf(false)
    private var attempt: Job? = null

    /** A scope that carries Compose's frame clock, which [pos] needs to animate. Set by the panel. */
    private lateinit var uiScope: CoroutineScope

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = GuardStore(this)
        gate = PinGate({ store.pinLock }, { store.pinLock = it })
        setContent { GuardTheme { Panel() } }
    }

    override fun onStop() {
        // Leaving the panel locks it again, at once and with no swipe, and drops a check still in flight.
        attempt?.cancel()
        unlocked = false
        lifecycleScope.launch { pos.snapTo(0f); drift.snapTo(0f); rest.snapTo(0f) } // Snapping needs no frame clock.
        super.onStop()
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun boot() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** Back from the home page, or the Lock button: one swipe back to the keypad. */
    private fun lock() {
        attempt?.cancel()
        unlocked = false
        attempt = uiScope.launch {
            launch { drift.animateTo(0f, tween(SWIPE_BACK_MS, easing = Decelerate)) }
            pos.animateTo(0f, tween(SWIPE_BACK_MS, easing = Decelerate))
            settleRest(0f)
        }
    }

    /** Holds the shifted shapes for a moment after a swipe has landed, then eases them to their normal place. */
    private suspend fun settleRest(target: Float) {
        delay(SETTLE_HOLD_MS)
        rest.animateTo(target, tween(SETTLE_MS, easing = Standard))
    }

    /** Brings the keypad back after a refused PIN, with the background travelling back too. */
    private suspend fun swipeBack() = coroutineScope {
        launch { drift.animateTo(0f, tween(SWIPE_BACK_MS, easing = Decelerate)) }
        pos.animateTo(0f, tween(SWIPE_BACK_MS, easing = Decelerate))
    }

    @Composable
    private fun Panel() {
        val scope = rememberCoroutineScope()
        SideEffect { uiScope = scope }
        // Ticks twice a second so the lockout and override countdowns move. Reading it is what redraws them.
        var tick by remember { mutableLongStateOf(now()) }
        LaunchedEffect(Unit) { while (true) { delay(500); tick = now() } }
        val bundle = remember(unlocked, tick / 2_000) { store.loadBundle() }
        val hash = bundle?.pinHash
        // The keypad and the home page stay out of screenshots and the recents preview. The no-PIN screen shows nothing private.
        SideEffect {
            if (hash != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        BackHandler(enabled = unlocked) { lock() }
        // Each page is only built while it can be seen.
        val keypadShown by remember { derivedStateOf { pos.value < 2f } }
        val homeShown by remember { derivedStateOf { pos.value > 1f } }
        ExpressiveBackground(page = { pos.value / 2f + drift.value - rest.value }) {
            Crossfade(hash == null, label = "pin") { noPin ->
                if (noPin) NoPinScreen() else Box(Modifier.fillMaxSize()) {
                    if (keypadShown && hash != null) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -pos.value.coerceIn(0f, 1f) * size.width }) { Keypad(hash, tick) }
                    }
                    if (homeShown) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = (2f - pos.value).coerceIn(0f, 1f) * size.width }) {
                            UnlockedPanel(bundle, tick) { tick = now() }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun UnlockedPanel(bundle: PolicyBundle?, tick: Long, onChanged: () -> Unit) {
        val blocks = bundle?.let { mergePolicy(it.shared, it.user).restrictions.blockInstalls } ?: false
        val left = if (overrideActive(store.installsOverrideUntil, store.installsOverrideBoot, tick, boot())) store.installsOverrideUntil - tick else 0
        UnlockedScreen(
            UnlockedState(blocks, left),
            onAllowInstalls = {
                store.installsOverrideBoot = boot()
                store.installsOverrideUntil = now() + INSTALLS_OVERRIDE_MS
                EventLog.record(this, "installs_override", "durationMs" to INSTALLS_OVERRIDE_MS)
                GuardService.notifyInstallsOverride(this)
                onChanged()
            },
            onLock = { lock() },
        )
    }

    @Composable
    private fun Keypad(hash: PinHash, tick: Long) {
        var entered by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var checking by remember { mutableStateOf(false) }
        var digits by remember { mutableStateOf(('0'..'9').shuffled()) } // A new layout every time the panel opens.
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
                    attempt = uiScope.launch {
                        // The check starts now, on its own thread, while the keypad is already leaving.
                        val check = async(Dispatchers.Default, CoroutineStart.DEFAULT) {
                            gate.attempt(pin, hash, now(), boot()).also {
                                when (it) {
                                    PinResult.Correct -> EventLog.record(this@MainActivity, "pin_attempt", "success" to true)
                                    is PinResult.Wrong -> EventLog.record(this@MainActivity, "pin_attempt", "success" to false, "lockedMs" to it.lockedMs)
                                    is PinResult.Locked -> Unit
                                }
                            }
                        }
                        var driftJob: Job? = null
                        val result = try {
                            pos.animateTo(1f, tween(SWIPE_OUT_MS, easing = Accelerate))
                            // The keypad is gone. Keep the background travelling for as long as the check takes.
                            driftJob = launch { drift.animateTo(DRIFT_DISTANCE, tween(DRIFT_MS, easing = Decelerate)) }
                            check.await()
                        } finally {
                            checking = false // Also when the Guard is left mid-check.
                        }
                        entered = ""
                        digits = ('0'..'9').shuffled()
                        when (result) {
                            PinResult.Correct -> {
                                unlocked = true
                                pos.animateTo(2f, tween(SWIPE_IN_MS, easing = Decelerate))
                                driftJob?.join()
                                settleRest(1f + DRIFT_DISTANCE)
                            }
                            is PinResult.Wrong -> {
                                message = if (result.lockedMs > 0) "" else "Wrong PIN. ${result.triesLeft} ${if (result.triesLeft == 1) "try" else "tries"} left."
                                swipeBack()
                            }
                            is PinResult.Locked -> swipeBack()
                        }
                    }
                }
            },
        )
    }
}
