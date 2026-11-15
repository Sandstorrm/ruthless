package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.text.font.FontFamily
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a Dock") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    paired -> {
                        Text("The Dock is paired.")
                        Text("Tablets plugged into its computer show up on this page.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    error.isNotEmpty() -> Text(error, color = MaterialTheme.colorScheme.error)
                    current == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Making a code...")
                    }
                    else -> {
                        Text(
                            "Paste one command into a terminal on the computer that will hold the tablets' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(selected = mode == "run", onClick = { mode = "run" }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Try it") }
                            SegmentedButton(selected = mode == "install", onClick = { mode = "install" }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Install") }
                        }
                        Text(
                            if (mode == "run") "Runs the Dock from a folder called ruthless-dock in the current directory. Nothing is installed; stop it with Ctrl+C and delete the folder to remove it."
                            else "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Linux with systemd only.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            SelectionContainer {
                                Text(if (mode == "run") current.run else current.install, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                        Text(
                            "One use. The code expires at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(current.expiresAt))}. It will not be shown again.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("Waiting for the Dock to pair. This closes when it does.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (current != null) {
                Button(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Dock command", if (mode == "run") current.run else current.install)))
                    }
                    toast("Command copied.")
                }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                    Text("Copy", Modifier.padding(start = 8.dp))
                }
            } else if (paired) {
                Button(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (!paired) TextButton(onClick = onDismiss) { Text(if (current != null) "Done" else "Close") }
        },
    )
}
