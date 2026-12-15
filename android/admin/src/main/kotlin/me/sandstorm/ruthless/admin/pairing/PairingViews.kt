package me.sandstorm.ruthless.admin.pairing

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.device.DeviceIconBadge
import me.sandstorm.ruthless.admin.device.ChipKind
import me.sandstorm.ruthless.admin.device.StatusChip
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.ui.QrCode
import me.sandstorm.ruthless.admin.ui.ConnectedChoice
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.NoteCard
import me.sandstorm.ruthless.admin.ui.ShapeSpinner
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.ViewSlide
import me.sandstorm.ruthless.admin.ui.WavyWaiting
import me.sandstorm.ruthless.admin.ui.bounceIn
import me.sandstorm.ruthless.admin.ui.springIn
import me.sandstorm.ruthless.admin.ui.rememberClient

/** The "Pairing token" step: the QR codes (once a Server URL is saved), the token itself, Copy and Done. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TokenStage(
    token: PairingToken,
    wantsQr: Boolean,
    serverUrl: String?,
    serverUrls: List<String>,
    serverKey: String?,
    serverUrlKnown: Boolean,
    view: Int,
    onView: (Int) -> Unit,
    setup: SetupCode?,
    toast: (String) -> Unit,
    onDone: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val codes: @Composable () -> Unit = {
        if (wantsQr && serverUrlKnown) {
            if (serverUrl != null) {
                QrPanel(serverUrl, serverUrls, serverKey, token.pairingToken, view, onView, setup)
            } else {
                NoteCard(Icons.Filled.Info, "QR codes need a Server URL. Set it in Settings first; the token below works on its own meanwhile.")
            }
        }
    }
    val rest: @Composable () -> Unit = {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Token", style = MaterialTheme.typography.titleLargeEmphasized)
                SelectionContainer { Text(token.pairingToken, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace) }
                Text(
                    "One use. Expires ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(token.expiresAt))}. It will not be shown again.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ExButton(
                    onClick = {
                        scope.launch {
                            val clip = ClipData.newPlainText("Pairing token", token.pairingToken)
                            // Keep the token out of the keyboard's clipboard suggestions and the paste preview.
                            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                            clipboard.setClipEntry(ClipEntry(clip))
                            toast("Pairing token copied.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("Copy", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
        }
        WavyWaiting("Waiting for the device to pair. This closes when it does.", Modifier.padding(horizontal = 8.dp))
        ExTonalButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done", style = MaterialTheme.typography.titleMedium) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // A wide sheet (a tablet) puts the code beside the token, so neither needs scrolling to.
        if (maxWidth >= 560.dp && wantsQr) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { codes() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { rest() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                codes()
                rest()
            }
        }
    }
}

/** The Pair / Guard app / Setup switcher and the code it shows. The code is dark on a white tile in both themes. */
@Composable
private fun QrPanel(serverUrl: String, serverUrls: List<String>, serverKey: String?, pairingToken: String, view: Int, onView: (Int) -> Unit, setup: SetupCode?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ConnectedChoice(listOf("Pair", "Guard app", "Setup"), view, onView)
        ViewSlide(view, Modifier.fillMaxWidth(), Alignment.CenterHorizontally) { shown ->
            when (shown) {
                0 -> QrTile(shown) { QrCode(pairingPayload(serverUrl, pairingToken, serverUrls, serverKey), contentDescription = "QR code that pairs the device") }
                1 -> QrTile(shown) { QrCode(guardApkUrl(serverUrl), contentDescription = "QR code that downloads the Guard app") }
                else -> when (setup) {
                    null -> Column(Modifier.padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ShapeSpinner(Modifier.size(72.dp))
                        Text("Making the setup code.", style = MaterialTheme.typography.titleMedium)
                    }
                    is SetupCode.Failed -> Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                        Text(setup.message, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(20.dp))
                    }
                    is SetupCode.Ready -> {
                        QrTile(shown) { QrCode(setup.payload, plain = true, contentDescription = "QR code for the Android setup wizard") }
                        NoteCard(
                            Icons.Filled.Info,
                            "For a device that has just been factory reset: on the first screen tap the same spot six times, then scan this. It sets up the Guard and pairs it. " +
                                if (setup.wifi) "It joins the Wi-Fi saved in Settings." else "No Wi-Fi is saved, so connect the device by hand when it asks. You can save one in Settings.",
                        )
                    }
                }
            }
        }
        if (isLoopback(serverUrl)) {
            Text("The Server URL only works on this machine. Devices can't reach it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

/** The big rounded white tile a code sits on; it bounces in, and again for each code. */
@Composable
private fun QrTile(view: Int, code: @Composable () -> Unit) {
    // White in both themes, as the code itself is: a scanner needs dark on light. The long setup code gets less margin.
    Box(Modifier.bounceIn(view).clip(RoundedCornerShape(if (view == 2) 28.dp else 44.dp)).background(Color.White).padding(if (view == 2) 4.dp else 20.dp)) { code() }
}

/** The Dock step: the tablets a Dock sees that no device is paired with, to install the Guard on or pair. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DockStage(
    tablets: List<Tablet>,
    working: Working?,
    failure: Pair<String, String>?,
    busy: Boolean,
    error: String,
    onAsk: (String, Tablet) -> Unit,
    onRefreshed: () -> Unit,
    onCancel: () -> Unit,
    onManual: () -> Unit,
    toast: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WavyWaiting("Dock is looking for new devices.", Modifier.padding(horizontal = 8.dp))
        if (tablets.isEmpty()) {
            NoteCard(Icons.Filled.Usb, "Nothing new yet. Plug a device into the Dock's computer.")
        }
        tablets.forEachIndexed { i, t ->
            Box(Modifier.springIn(i)) {
                UnpairedRow(t, working, failure?.takeIf { it.first == t.serial }?.second, onAsk, onRefreshed, toast)
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ExTextButton(onClick = onCancel) { Text("Cancel") }
            ExTonalButton(onClick = onManual, enabled = !busy && working == null, modifier = Modifier.weight(1f)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Pair manually", Modifier.padding(start = if (busy) 8.dp else 0.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** A tablet the Dock found that no device is paired with: install the Guard on it, or pair it once the Guard is there. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnpairedRow(t: Tablet, working: Working?, failure: String?, onAsk: (String, Tablet) -> Unit, onRefreshed: () -> Unit, toast: (String) -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val mine = working?.serial == t.serial
    val meta = listOfNotNull(
        t.androidVersion?.let { "Android $it" },
        t.batteryPercent?.let { "$it%${if (t.charging == true) " charging" else ""}" },
    ).joinToString(" · ")
    val action = when (t.need) {
        "new" -> "install"
        "set_up" -> "pair"
        else -> null
    }
    val text = when {
        mine || t.need == "busy" -> t.busy ?: "Working..."
        t.need == "set_up" -> "The Guard is installed. Ready to pair."
        t.need == "new" -> "The Guard is not installed."
        t.need == "adb_blocked" -> t.notice ?: needText(t.need, t.accountTypes) // The Dock's own reason over the guess.
        else -> needText(t.need, t.accountTypes)
    }
    val name = t.displayName()
    ExpressiveCard(Modifier.fillMaxWidth(), tone = if (action != null) Tone.Secondary else Tone.Neutral) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                DeviceIconBadge("tablet", Tone.Primary, size = 56.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleLargeEmphasized)
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(
                    enabled = !refreshing,
                    onClick = {
                        scope.launch {
                            refreshing = true
                            try {
                                val r = client.post("/api/admin/docks/${t.dockId}/refresh")
                                val refreshed = (r as? JsonObject)?.get("refreshed")?.jsonPrimitive?.booleanOrNull
                                if (refreshed != true) toast("The Dock did not answer for $name. It may be stuck: restart it on its computer.")
                            } catch (e: AdminApiException) {
                                toast(if (e.error == "dock_offline") "The Dock is offline." else "Could not refresh.")
                            } catch (_: IOException) {
                                toast("Could not reach the Server.")
                            } finally {
                                refreshing = false
                                onRefreshed()
                            }
                        }
                    },
                ) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Refresh, contentDescription = "Refresh $name")
                }
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (failure != null) {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                    Text(failure, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                }
            }
            if (mine || t.need == "busy") StatusChip(if (mine && working.kind == "pair") "Pairing" else "Working", ChipKind.Busy)
            if (action != null && !mine && t.need != "busy") {
                ExButton(enabled = working == null, onClick = { onAsk(action, t) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (action == "install") "Install Guard" else "Pair", style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
        }
    }
}
