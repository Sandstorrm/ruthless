package me.sandstorm.ruthless.guard

import android.content.Intent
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.sandstorm.ruthless.core.model.PinHash
import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.policy.mergePolicy

private const val MAX_PIN_LENGTH = 12

/** The hidden way to the removal screen: this many taps on the home page title, no more than this far apart. */
private const val REMOVAL_TAPS = 10
private const val TAP_GAP_MS = 2_000L

/** One swipe from the keypad to the home page, one back. The PIN is checked while it starts, and takes far less than it does. */
private const val SWIPE_MS = 480
private const val SWIPE_BACK_MS = 460
/** After a swipe lands the shapes hold their shifted place this long, then ease back to normal. Same for lock and unlock. */
private const val SETTLE_HOLD_MS = 1_200L
private const val SETTLE_MS = 900
private val Standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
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

    /** Where the background rests, in pages: 0 on the lock page, 1 on the home page. Moves only in [settleRest]. */
    private val rest = Animatable(0f)
    private var unlocked by mutableStateOf(false)
    private var attempt: Job? = null

    /** The ten title taps were made and a PIN has passed since: the home page offers removal. Lost when the Guard is left. */
    private var removalArmed by mutableStateOf(false)
    private var removal by mutableStateOf<RemovalUi>(RemovalUi.Idle)
    private var titleTaps = 0
    private var lastTapAt = 0L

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
        removalArmed = false
        if (removal != RemovalUi.Working) removal = RemovalUi.Idle
        lifecycleScope.launch { pos.snapTo(0f); rest.snapTo(0f) } // Snapping needs no frame clock.
        super.onStop()
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun boot() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** Back from the home page, or the removal taps: one swipe back to the keypad. */
    private fun lock(arm: Boolean = false) {
        attempt?.cancel()
        unlocked = false
        removalArmed = arm
        attempt = uiScope.launch {
            // The unlock swipe mirrored: same length and curve, then the same hold and settle.
            pos.animateTo(0f, tween(SWIPE_MS, easing = Standard))
            settleRest(0f)
        }
    }

    /** Holds the shifted shapes for a moment after a swipe has landed, then eases them to their normal place. */
    private suspend fun settleRest(target: Float) {
        delay(SETTLE_HOLD_MS)
        rest.animateTo(target, tween(SETTLE_MS, easing = Standard))
    }

    /** Brings the keypad back after a refused PIN, with the background travelling back too. */
    private suspend fun swipeBack() = pos.animateTo(0f, tween(SWIPE_BACK_MS, easing = Decelerate))

    @Composable
    private fun Panel() {
        val scope = rememberCoroutineScope()
        SideEffect { uiScope = scope }
        // Ticks twice a second so the lockout and override countdowns move. Reading it is what redraws them.
        var tick by remember { mutableLongStateOf(now()) }
        LaunchedEffect(Unit) { while (true) { delay(500); tick = now() } }
        val bundle = remember(unlocked, tick / 2_000) { store.loadBundle() }
        val hash = bundle?.pinHash
        val paired = remember(tick / 2_000) { store.pairing != null }
        // The keypad and the home page stay out of screenshots and the recents preview. The no-PIN screen shows nothing private.
        SideEffect {
            if (hash != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        BackHandler(enabled = unlocked) { lock() }
        // The home page is built up front, off screen, so the swipe does not pay for its first layout. The keypad leaves
        // the tree once the home page has landed, so a fresh one (with a new shuffle) is built for the next lock.
        val keypadShown by remember { derivedStateOf { pos.value < 2f } }
        ExpressiveBackground(page = { pos.value / 2f - rest.value }) {
            Crossfade(hash == null, label = "pin") { noPin ->
                if (noPin) NoPinScreen(onScan = if (paired) null else ({ startActivity(Intent(this@MainActivity, ScanActivity::class.java)) })) else Box(Modifier.fillMaxSize()) {
                    if (keypadShown && hash != null) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -pos.value.coerceIn(0f, 1f) * size.width }) { Keypad(hash, tick) }
                    }
                    run {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = (2f - pos.value).coerceIn(0f, 1f) * size.width }) {
                            UnlockedPanel(bundle, tick) { tick = now() }
                        }
                    }
                }
            }
        }
    }

    /** Ten taps in a row on the title, each within [TAP_GAP_MS] of the last, send the Guard back to the keypad armed for removal. */
    private fun onTitleTap() {
        if (!unlocked) return
        val t = now()
        titleTaps = if (t - lastTapAt > TAP_GAP_MS) 1 else titleTaps + 1
        lastTapAt = t
        if (titleTaps >= REMOVAL_TAPS) {
            titleTaps = 0
            lock(arm = true)
        }
    }

    private fun confirmRemoval() {
        if (!unlocked || !removalArmed) return
        removal = RemovalUi.Working
        lifecycleScope.launch {
            val told = withContext(Dispatchers.IO) { GuardRemoval.tellServer(this@MainActivity) }
            if (told is ServerNotice.Failed) removal = RemovalUi.ServerUnreachable(told.reason) else finishRemoval()
        }
    }

    private fun finishRemoval() {
        if (!removalArmed) return
        removal = RemovalUi.Working
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { GuardRemoval.releaseDevice(this@MainActivity) }
            GuardRemoval.requestUninstall(this@MainActivity)
            removal = RemovalUi.Idle
        }
    }

    @Composable
    private fun UnlockedPanel(bundle: PolicyBundle?, tick: Long, onChanged: () -> Unit) {
        val blocks = bundle?.let { mergePolicy(it.shared, it.user).restrictions.blockInstalls } ?: false
        val left = if (overrideActive(store.installsOverrideUntil, store.installsOverrideBoot, tick, boot())) store.installsOverrideUntil - tick else 0
        val addresses = remember(tick / 2_000) { store.pairing?.addresses.orEmpty() }
        UnlockedScreen(
            UnlockedState(blocks, left, removalArmed && unlocked, removal, addresses),
            onSaveAddresses = { text, done -> saveAddressList(text, done) },
            onTitleTap = { onTitleTap() },
            onRemoveClick = { if (unlocked && removalArmed) removal = RemovalUi.Confirm },
            onRemoveConfirm = { confirmRemoval() },
            onRemoveAnyway = { finishRemoval() },
            onRemovalDismiss = { removal = RemovalUi.Idle },
            onAllowInstalls = {
                // The page is built while locked (off screen). Nothing on it works until a PIN has passed.
                if (!unlocked) return@UnlockedScreen
                store.installsOverrideBoot = boot()
                store.installsOverrideUntil = now() + INSTALLS_OVERRIDE_MS
                EventLog.record(this, "installs_override", "durationMs" to INSTALLS_OVERRIDE_MS)
                GuardService.notifyInstallsOverride(this)
                onChanged()
            },
        )
    }

    /** Checks the new addresses in the box (the hello check against the pinned key) and keeps the list if they all pass. */
    private fun saveAddressList(text: String, done: (AddressSaveResult) -> Unit) {
        if (!unlocked) return done(AddressSaveResult.Refused("Locked."))
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val p = store.pairing ?: return@withContext AddressSaveResult.Refused("Not paired.")
                saveAddresses(text, p.addresses) { GuardServers.check(this@MainActivity, it, p.serverKey) }
            }
            if (result is AddressSaveResult.Saved) {
                // The pairing may have changed while the checks ran (a rotation): keep everything but the list.
                store.pairing = store.pairing?.copy(serverUrl = result.urls.first(), serverUrls = result.urls)
                GuardService.paired(this@MainActivity) // The live channel reconnects through the new list.
            }
            done(result)
        }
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
                        // The swipe starts now and the PIN is checked on its own thread while it begins.
                        val swipe = launch { pos.animateTo(2f, tween(SWIPE_MS, easing = Standard)) }
                        val check = async(Dispatchers.Default) {
                            gate.attempt(pin, hash, now(), boot()).also {
                                when (it) {
                                    PinResult.Correct -> EventLog.record(this@MainActivity, "pin_attempt", "success" to true)
                                    is PinResult.Wrong -> EventLog.record(this@MainActivity, "pin_attempt", "success" to false, "lockedMs" to it.lockedMs)
                                    is PinResult.Locked -> Unit
                                }
                            }
                        }
                        val result = try {
                            check.await()
                        } finally {
                            checking = false // Also when the Guard is left mid-check.
                        }
                        when (result) {
                            PinResult.Correct -> {
                                unlocked = true
                                swipe.join()
                                settleRest(1f)
                            }
                            else -> {
                                // Refused: the swipe has barely begun, so turn it round.
                                swipe.cancel()
                                entered = ""
                                digits = ('0'..'9').shuffled()
                                if (result is PinResult.Wrong && result.lockedMs == 0L) {
                                    message = "Wrong PIN. ${result.triesLeft} ${if (result.triesLeft == 1) "try" else "tries"} left."
                                }
                                swipeBack()
                            }
                        }
                    }
                }
            },
        )
    }
}
