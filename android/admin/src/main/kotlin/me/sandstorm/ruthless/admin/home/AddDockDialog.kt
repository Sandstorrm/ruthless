package me.sandstorm.ruthless.admin.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExChoiceRow
import me.sandstorm.ruthless.admin.ui.ExSheet
import me.sandstorm.ruthless.admin.ui.ExSheetTitle
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient

/** The words for a failed `POST /api/admin/docks/codes`. */
fun dockCodeError(e: Throwable): String = when ((e as? AdminApiException)?.error) {
    "server_url_required" -> "Set the Server URL first (in Settings), so the command knows where to download the Dock from."
    "dock_missing" -> "This Server was built without the Dock program, so it has nothing to hand out."
    else -> "Could not make a code."
}

/**
 * The panel's Add a Dock: makes a one-time code and the two commands that carry it, then watches for the Dock that uses
 * it. [known] are the ids of the Docks that already exist, so the new one can be told apart. [onPaired] runs once it appears.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddDockDialog(known: Set<String>, onDismiss: () -> Unit, onPaired: () -> Unit) {
    val client = rememberClient()
    val toast = rememberToast()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val before = remember { known }
    var code by remember { mutableStateOf<DockCode?>(null) }
    var mode by remember { mutableStateOf("run") }
    var error by remember { mutableStateOf("") }
    var paired by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            code = AdminJson.decodeFromJsonElement(DockCode.serializer(), client.post("/api/admin/docks/codes"))
        } catch (e: IOException) {
            error = dockCodeError(e)
        }
    }

    // While the code is on screen, watch for the Dock that uses it.
    val current = code
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        while (System.currentTimeMillis() <= current.expiresAt) {
            delay(2000)
            try {
                val docks = AdminJson.decodeFromJsonElement(DocksPayload.serializer(), client.get("/api/admin/docks")).docks
                if (docks.any { it.id !in before }) {
                    code = null
                    paired = true
                    onPaired()
                    return@LaunchedEffect
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Try again on the next beat.
            }
        }
    }

    ExSheet(onDismiss) { close ->
        ExSheetTitle("Add a Dock", Tone.Primary) { Icon(Icons.Filled.Terminal, contentDescription = null, Modifier.size(32.dp), tint = Tone.Primary.onContainer()) }
        when {
            paired -> {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Tone.Primary.container()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The Dock is paired.", style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, color = Tone.Primary.onContainer())
                    Text("Tablets plugged into its computer show up on this page.", style = MaterialTheme.typography.bodyLarge, color = Tone.Primary.onContainer())
                }
                ExButton(onClick = close, Modifier.fillMaxWidth()) { Text("Done", style = MaterialTheme.typography.titleMedium) }
            }
            error.isNotEmpty() -> {
                Text(
                    error, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(20.dp),
                )
                ExTonalButton(onClick = close, Modifier.fillMaxWidth()) { Text("Close") }
            }
            current == null -> {
                Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LoadingIndicator(Modifier.size(72.dp))
                    Text("Making a code...", style = MaterialTheme.typography.titleMedium)
                }
                ExTonalButton(onClick = close, Modifier.fillMaxWidth()) { Text("Close") }
            }
            else -> {
                Text(
                    "Paste one command into a terminal on the computer that will hold the tablets' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExChoiceRow(listOf("Try it", "Install"), if (mode == "run") 0 else 1, onSelect = { mode = if (it == 0) "run" else "install" })
                Text(
                    if (mode == "run") "Runs the Dock from a folder called ruthless-dock in the current directory. Nothing is installed; stop it with Ctrl+C and delete the folder to remove it."
                    else "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Linux with systemd only.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.animateContentSize(),
                )
                SelectionContainer {
                    Text(
                        if (mode == "run") current.run else current.install,
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                    )
                }
                Text(
                    "One use. The code expires at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(current.expiresAt))}. It will not be shown again.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Tone.Secondary.container()).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(Modifier.size(40.dp), color = Tone.Secondary.onContainer())
                    Text("Waiting for the Dock to pair. This closes when it does.", style = MaterialTheme.typography.bodyMedium, color = Tone.Secondary.onContainer(), modifier = Modifier.weight(1f))
                }
                ExButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Dock command", if (mode == "run") current.run else current.install)))
                    }
                    toast("Command copied.")
                }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, Modifier.size(24.dp))
                    Text("Copy", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
                }
                ExTonalButton(onClick = close, Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}
