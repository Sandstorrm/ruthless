package me.sandstorm.ruthless.admin.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.StartedCommand
import me.sandstorm.ruthless.admin.device.DeviceKindPicker
import me.sandstorm.ruthless.admin.device.awaitCommand
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.DialogFrame
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.HeroBackdrop
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.PairedCelebration
import me.sandstorm.ruthless.admin.ui.SoftTextField
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.accent
import me.sandstorm.ruthless.admin.ui.fadingEdges
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberToast
import androidx.compose.runtime.CompositionLocalProvider
import me.sandstorm.ruthless.admin.ui.LocalReturnHere
import me.sandstorm.ruthless.admin.ui.Reopen

private enum class Stage { Form, Dock, Token }

/** How long the "Paired" picture stays before the sheet closes itself. */
private const val CELEBRATE_MS = 1_800L

/** The pairing token is waiting; the Dock is busy with a tablet. */
internal data class Working(val serial: String, val dockId: String, val commandId: String, val kind: String)

/** The setup wizard code: its text, or what went wrong. */
internal sealed interface SetupCode {
    data class Ready(val payload: String, val wifi: Boolean) : SetupCode
    data class Failed(val message: String) : SetupCode
}

private val SETUP_ERRORS = mapOf(
    "server_url_required" to "The setup code needs a Server URL. Set it in Settings first.",
    "server_url_loopback" to "The Server URL only works on this machine, so a device could not download the Guard from it. Change it in Settings.",
    "apk_missing" to "This Server has no signed Guard APK to hand out.",
)

/**
 * The pairing dialog for [userId] (like the panel's "Pair a device"): asks for the device's name and kind, then issues a
 * one-time pairing token and shows it with the Pair, Guard app and Setup QR codes (phones and tablets; a laptop or
 * desktop is set up at its keyboard, so it gets the token only). With a Dock online, a phone or tablet is first offered
 * the tablets the Dock sees ("Pair manually" goes on to the token). While the token is on screen the Server's device list
 * is read every 2 seconds, and when the new device appears this runs [onPaired] (so the caller reloads), says so in a
 * snackbar and calls [onDismiss].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PairingDialog(userId: String, userName: String, onDismiss: () -> Unit, onPaired: () -> Unit, start: Map<String, String> = emptyMap()) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val outer = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val host = remember { SnackbarHostState() }
    val toast = rememberToast(host)

    // [start] is where Return found the dialog; empty for a new one.
    // The token step is reached again below, with a new token.
    var stage by remember { mutableStateOf(Stage.entries.firstOrNull { it.name == start["stage"] && it != Stage.Token } ?: Stage.Form) }
    var name by remember { mutableStateOf(start["name"].orEmpty()) }
    var icon by remember { mutableStateOf(start["icon"] ?: "phone") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf<PairingToken?>(null) }
    // The devices this User had when the token was made. A device that shows up after that is the one that paired.
    var before by remember { mutableStateOf<Set<String>?>(null) }
    var view by remember { mutableIntStateOf(start["view"]?.toIntOrNull() ?: 0) }
    var setup by remember { mutableStateOf<SetupCode?>(null) }
    var serverUrl by remember { mutableStateOf<String?>(null) }
    var serverUrlKnown by remember { mutableStateOf(false) }
    var serverUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var serverKey by remember { mutableStateOf<String?>(null) }
    var docks by remember { mutableStateOf<List<DockInfo>>(emptyList()) }
    var working by remember { mutableStateOf<Working?>(null) }
    var failure by remember { mutableStateOf<Pair<String, String>?>(null) }
    /** Set once the device has paired: what to say while the celebration shows. */
    var paired by remember { mutableStateOf<String?>(null) }

    /** Shows the celebration for a moment, then closes and says [message] in the app's snackbar (also if closed early). */
    suspend fun celebrate(message: String) {
        paired = message
        try {
            delay(CELEBRATE_MS)
        } finally {
            onDismiss()
            app.scope.launch { outer.showSnackbar(message) }
        }
    }

    // Pairing by hand is the way when no Dock is looking, and the fallback when one is.
    val dockOnline = docks.any { it.online }
    // A laptop or desktop is set up at its keyboard, so only phones and tablets get QR codes.
    val wantsQr = icon == "phone" || icon == "tablet"

    suspend fun readDocks() {
        try {
            docks = client.getAs<DockInfos>("/api/admin/docks").docks
        } catch (_: IOException) {
        } catch (_: SerializationException) {
        }
    }

    suspend fun deviceIds(): Set<String> =
        client.getAs<DeviceRefs>("/api/admin/devices").devices.filter { it.userId == userId }.map { it.id }.toSet()

    // The Server URL decides whether QR codes can be drawn.
    LaunchedEffect(Unit) {
        val setting = try {
            client.getAs<ServerUrlSetting>("/api/admin/settings/server-url")
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
        serverUrl = setting?.primary
        serverUrls = setting?.serverUrls.orEmpty()
        serverKey = setting?.serverKey
        serverUrlKnown = true
    }

    // While the dialog is open, keep the Docks and the tablets they see fresh.
    LaunchedEffect(stage == Stage.Token, working) {
        if (stage == Stage.Token) return@LaunchedEffect
        while (true) {
            readDocks()
            delay(if (working != null) 1500 else 2500)
        }
    }

    // While the token is on screen, watch for the device that uses it: close the dialog and show the new device.
    LaunchedEffect(token, before) {
        val t = token ?: return@LaunchedEffect
        val known = before ?: return@LaunchedEffect
        while (System.currentTimeMillis() <= t.expiresAt) {
            delay(2000)
            val added = try {
                client.getAs<DeviceRefs>("/api/admin/devices").devices.firstOrNull { it.userId == userId && it.id !in known }
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null
            }
            if (added != null) {
                onPaired()
                celebrate("${added.name} paired.")
                return@LaunchedEffect
            }
        }
    }

    // The first time the Setup view is opened for a token, ask the Server for the setup wizard code.
    LaunchedEffect(view, token) {
        val t = token ?: return@LaunchedEffect
        if (view != 2 || setup != null) return@LaunchedEffect
        setup = try {
            val body = buildJsonObject { put("pairingToken", t.pairingToken) }
            val r = AdminJson.decodeFromJsonElement(SetupQr.serializer(), client.post("/api/admin/setup-qr", body))
            SetupCode.Ready(r.payload, r.wifi)
        } catch (e: AdminApiException) {
            SetupCode.Failed(SETUP_ERRORS[e.error] ?: "Could not make the setup code.")
        } catch (_: IOException) {
            SetupCode.Failed("Could not make the setup code.")
        } catch (_: SerializationException) {
            SetupCode.Failed("Could not make the setup code.")
        }
    }

    // Follow the install or pair the Dock was asked for, until it answers.
    LaunchedEffect(working) {
        val w = working ?: return@LaunchedEffect
        val c = client.awaitCommand("/api/admin/docks/${w.dockId}/commands", w.commandId, tries = Int.MAX_VALUE, everyMs = 1500)
        if (w.kind == "pair" && c?.status == "done") {
            // `working` stays set: clearing it would restart this effect and cut the celebration short.
            onPaired()
            celebrate("Paired. The Guard is connecting.")
            return@LaunchedEffect
        }
        working = null
        if (c == null || c.status != "done") {
            failure = w.serial to (c?.detail ?: if (c?.status == "expired") "The Dock did not pick it up in time." else "The Dock could not do it.")
        } else {
            toast("Guard installed. Pair it next.")
        }
    }

    fun issue(deviceName: String) {
        scope.launch {
            error = ""
            busy = true
            try {
                val known = deviceIds()
                val body = buildJsonObject {
                    put("deviceName", deviceName)
                    put("deviceIcon", icon)
                }
                val made = AdminJson.decodeFromJsonElement(PairingToken.serializer(), client.post("/api/admin/users/$userId/pairing-tokens", body))
                before = known
                token = made
                stage = Stage.Token
            } catch (_: IOException) {
                error = "Could not make a pairing token."
            } catch (_: SerializationException) {
                error = "Could not make a pairing token."
            } finally {
                busy = false
            }
        }
    }

    fun next() {
        val n = name.trim()
        if (n.isEmpty()) return
        name = n
        if (wantsQr && dockOnline) stage = Stage.Dock else issue(n)
    }
    LaunchedEffect(Unit) { if (start["stage"] == Stage.Token.name) issue(name) }

    /** Asks the Dock to install the Guard on, or pair, a tablet it found. */
    fun ask(kind: String, t: Tablet) {
        failure = null
        scope.launch {
            try {
                val body = if (kind == "pair") buildJsonObject {
                    put("userId", userId)
                    put("deviceName", name)
                    put("deviceIcon", icon)
                } else null
                val serial = java.net.URLEncoder.encode(t.serial, "UTF-8").replace("+", "%20")
                val started = AdminJson.decodeFromJsonElement(StartedCommand.serializer(), client.post("/api/admin/docks/${t.dockId}/tablets/$serial/$kind", body))
                working = Working(t.serial, t.dockId, started.commandId, kind)
            } catch (e: AdminApiException) {
                failure = t.serial to when (e.error) {
                    "server_url_required" -> "Set the Server URL in Settings first."
                    "apk_missing" -> "This Server has no Guard APK to install."
                    "already_paired" -> "This device is already paired to a device."
                    "dock_offline" -> "The Dock is offline."
                    else -> "Could not start that."
                }
            } catch (_: IOException) {
                failure = t.serial to "Could not start that."
            } catch (_: SerializationException) {
                failure = t.serial to "Could not start that."
            }
        }
    }

    // The steps shown in the header: naming, the Dock's tablets (only with a Dock looking), and the codes.
    val steps = if (wantsQr && dockOnline) 3 else 2
    val step = when (stage) {
        Stage.Form -> 1
        Stage.Dock -> 2
        Stage.Token -> steps
    }

    // A jump from in here comes back to the same step.
    val here = Reopen("pair:$userId", "pairing", mapOf("stage" to stage.name, "name" to name, "icon" to icon, "view" to view.toString()))
    CompositionLocalProvider(LocalReturnHere provides here) {
    DialogFrame(onDismiss = onDismiss, snackbar = host) { close ->
        val scroll = rememberScrollState()
        Column(
            Modifier.weight(1f, fill = false).fadingEdges(scroll).verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val done = paired
            if (done != null) {
                PairedCelebration(done)
                return@Column
            }
            StepHeader(
                title = if (stage == Stage.Token && token != null) "Pairing token" else "Pair a device",
                userName = userName, step = step, steps = steps,
            )
            when {
                stage == Stage.Dock -> DockStage(
                    tablets = unpairedTablets(docks), working = working, failure = failure, busy = busy, error = error,
                    onAsk = { k, t -> ask(k, t) },
                    onRefreshed = { scope.launch { readDocks() } },
                    onCancel = close,
                    onManual = { issue(name) },
                    toast = toast,
                )
                stage == Stage.Token && token != null -> TokenStage(
                    token = token!!, wantsQr = wantsQr, serverUrl = serverUrl, serverUrls = serverUrls, serverKey = serverKey, serverUrlKnown = serverUrlKnown,
                    view = view, onView = { view = it }, setup = setup, toast = toast, onDone = close,
                )
                else -> {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    SoftTextField(
                        value = name,
                        onValueChange = { name = it.take(100) },
                        label = "Device name",
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onNext = { next() }),
                        modifier = Modifier.focusRequester(focus),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Device kind", style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.padding(horizontal = 8.dp))
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            DeviceKindPicker(icon, { icon = it }, Modifier.padding(8.dp))
                        }
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        }
        // The form's buttons stay put under the scrolling part, so they are in reach with the keyboard up.
        if (paired == null && stage == Stage.Form) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                ExTextButton(onClick = close) { Text("Cancel") }
                ExButton(onClick = { next() }, enabled = !busy && name.isNotBlank(), modifier = Modifier.weight(1f)) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (wantsQr && dockOnline) "Next" else "Make token", style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
        }
    }
    }
}

/** The sheet's header: the title big on the primary color, who it is for, and a bar per step (the current one wide). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepHeader(title: String, userName: String, step: Int, steps: Int) {
    val tone = Tone.Primary
    HeroBackdrop(tone, Modifier.fillMaxWidth(), corner = 36.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.headlineMediumEmphasized, color = tone.onContainer())
                Text("For $userName", style = MaterialTheme.typography.titleMedium, color = tone.onContainer().copy(alpha = 0.8f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 1..steps) {
                    val width by animateDpAsState(if (i == step) 48.dp else 16.dp, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "step")
                    Box(Modifier.width(width.coerceAtLeast(0.dp)).height(8.dp).clip(CircleShape).background(if (i <= step) tone.accent() else tone.onContainer().copy(alpha = 0.25f)))
                }
                Text("Step $step of $steps", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLargeEmphasized, color = tone.onContainer().copy(alpha = 0.8f))
            }
        }
    }
}
