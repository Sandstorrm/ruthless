package me.sandstorm.ruthless.admin.pairing

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.device.DeviceIconBadge
import me.sandstorm.ruthless.admin.device.StatusChip
import me.sandstorm.ruthless.admin.device.Tone
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.ui.QrCode
import me.sandstorm.ruthless.admin.ui.rememberClient

/** The "Pairing token" step: the QR codes (once a Server URL is saved), the token itself, Copy and Done. */
@Composable
internal fun TokenStage(
    token: PairingToken,
    wantsQr: Boolean,
    serverUrl: String?,
    serverUrlKnown: Boolean,
    view: Int,
    onView: (Int) -> Unit,
    setup: SetupCode?,
    toast: (String) -> Unit,
    onDone: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (wantsQr && serverUrlKnown) {
            if (serverUrl != null) {
                QrPanel(serverUrl, token.pairingToken, view, onView, setup)
            } else {
                Text("QR codes need a Server URL. Set it in Settings first; the token below works on its own meanwhile.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer { Text(token.pairingToken, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace) }
                Text(
                    "One use. Expires ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(token.expiresAt))}. It will not be shown again.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text("Waiting for the device to pair. This closes when it does.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text("Done") }
            Button(
                onClick = {
                    scope.launch {
                        val clip = ClipData.newPlainText("Pairing token", token.pairingToken)
                        // Keep the token out of the keyboard's clipboard suggestions and the paste preview.
                        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                        clipboard.setClipEntry(ClipEntry(clip))
                        toast("Pairing token copied.")
                    }
                },
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Copy", Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The Pair / Guard app / Setup switcher and the code it shows. The code is dark on white in both themes. */
@Composable
private fun QrPanel(serverUrl: String, pairingToken: String, view: Int, onView: (Int) -> Unit, setup: SetupCode?) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Pair", "Guard app", "Setup").forEachIndexed { i, label ->
                    SegmentedButton(selected = view == i, onClick = { onView(i) }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(label, maxLines = 1) }
                }
            }
            when (view) {
                0 -> QrCode(pairingPayload(serverUrl, pairingToken), contentDescription = "QR code that pairs the device")
                1 -> QrCode(guardApkUrl(serverUrl), contentDescription = "QR code that downloads the Guard app")
                else -> when (setup) {
                    null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Making the setup code.", style = MaterialTheme.typography.bodyMedium)
                    }
                    is SetupCode.Failed -> Text(setup.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp))
                    is SetupCode.Ready -> {
                        QrCode(setup.payload, plain = true, contentDescription = "QR code for the Android setup wizard")
                        Text(
                            "For a tablet that has just been factory reset: on the first screen tap the same spot six times, then scan this. It sets up the Guard and pairs it. " +
                                if (setup.wifi) "It joins the Wi-Fi saved in Settings." else "No Wi-Fi is saved, so connect the tablet by hand when it asks. You can save one in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
            }
            if (isLoopback(serverUrl)) {
                Text("The Server URL only works on this machine. Tablets can't reach it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

/** The Dock step: the tablets a Dock sees that no device is paired with, to install the Guard on or pair. */
@OptIn(ExperimentalLayoutApi::class)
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Dock is looking for new devices.", style = MaterialTheme.typography.bodyMedium)
        }
        if (tablets.isEmpty()) {
            Text("Nothing new yet. Plug a tablet into the Dock's computer.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        tablets.forEach { t ->
            UnpairedRow(t, working, failure?.takeIf { it.first == t.serial }?.second, onAsk, onRefreshed, toast)
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("Cancel") }
            OutlinedButton(onClick = onManual, enabled = !busy && working == null, modifier = Modifier.padding(start = 8.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Pair manually", Modifier.padding(start = if (busy) 8.dp else 0.dp))
            }
        }
    }
}

/** A tablet the Dock found that no device is paired with: install the Guard on it, or pair it once the Guard is there. */
@OptIn(ExperimentalLayoutApi::class)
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
        else -> needText(t.need, t.accountTypes)
    }
    val name = t.displayName()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                DeviceIconBadge("phone")
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (failure != null) Text(failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (mine || t.need == "busy") StatusChip(if (mine && working.kind == "pair") "Pairing" else "Working", Tone.Warn)
                if (action != null && !mine && t.need != "busy") {
                    Button(enabled = working == null, onClick = { onAsk(action, t) }) { Text(if (action == "install") "Install Guard" else "Pair") }
                }
            }
        }
    }
}
