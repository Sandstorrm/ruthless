package me.sandstorm.ruthless.admin.settings

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.Route
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminClient
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.ConfirmDialog
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient

/**
 * Settings > Docks: the paired Docks and how to add one. Their tablets are on Home. Each Dock is an item of a connected list:
 * its name, `Dock v27 · linux`, chips (Removing, Out of date, Online) and the buttons it allows (Update, Remove or Remove now).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocksGroup(docks: LoadState<DocksDto>, serverUrlSet: Boolean, nav: AdminNav, onChanged: () -> Unit, onRetry: () -> Unit) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val snack = LocalSnackbar.current
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<DockDto?>(null) }
    var forgetting by remember { mutableStateOf<DockDto?>(null) }
    var updating by remember { mutableStateOf(setOf<String>()) }
    val ready = (docks as? LoadState.Ready)?.value

    ConnectedGroup {
        row {
            RowText(
                "Paired Docks",
                "Computers with ADB access to the tablets, usually the one that charges them overnight. A Dock finds tablets that are plugged in and sets up new ones." +
                    if (serverUrlSet) "" else " Set the Server URL before adding one.",
            )
            FilledTonalButton(onClick = { adding = true }, enabled = serverUrlSet && ready != null) {
                Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp))
                Text("Add a Dock", Modifier.padding(start = 8.dp))
            }
        }
        when (docks) {
            LoadState.Loading -> row { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } }
            is LoadState.Failed -> row(onClick = onRetry) {
                Text("Could not load the Docks", style = MaterialTheme.typography.titleMedium)
                Text("${docks.message}. Tap to try again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is LoadState.Ready -> {
                if (docks.value.docks.isEmpty()) row { Text("No Docks yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                for (d in docks.value.docks) row {
                    val outdated = DockRules.outdated(d, docks.value.serverVersion)
                    val removingNow = d.removalRequestedAt != null
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                        Surface(Modifier.size(40.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Computer, contentDescription = null, Modifier.size(22.dp)) }
                        }
                        androidx.compose.foundation.layout.Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(d.name, style = MaterialTheme.typography.titleMedium)
                            val meta = DockRules.meta(d)
                            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (outdated && !d.canSelfManage) Text("Too old to update from here. Update it by hand once.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (removingNow) StatusChip("Removing", ChipTone.Warn)
                                if (outdated) StatusChip("Out of date", ChipTone.Warn)
                                StatusChip(if (d.online) "Online" else "Offline", if (d.online) ChipTone.Good else ChipTone.Neutral)
                            }
                            if (!d.online) Text("Last seen ${DockRules.ago(d.lastSeenAt, System.currentTimeMillis())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (removingNow) Text("Waiting for the Dock to remove itself.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // The panel's buttons: Update when it is out of date, online and can update itself; Remove / Revoke, or Remove now once asked.
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (outdated && d.canSelfManage && d.online && !removingNow && d.version != null) {
                                val busy = d.id in updating
                                FilledTonalButton(enabled = !busy, onClick = {
                                    updating = updating + d.id
                                    app.scope.launch {
                                        val message = updateDock(client, d, docks.value.serverVersion)
                                        updating = updating - d.id
                                        onChanged()
                                        snack.showSnackbar(message)
                                    }
                                }) {
                                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Download, contentDescription = null, Modifier.size(18.dp))
                                    Text("Update", Modifier.padding(start = 8.dp))
                                }
                            }
                            if (removingNow) TextButton(onClick = { forgetting = d }) { Text("Remove now", color = MaterialTheme.colorScheme.error) }
                            else IconButton(onClick = { removing = d }) {
                                Icon(Icons.Filled.LinkOff, contentDescription = "${if (d.canSelfManage) "Remove" else "Revoke"} ${d.name}", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        AddDockDialog(
            known = ready?.docks?.map { it.id }.orEmpty().toSet(),
            nav = nav,
            onDismiss = { adding = false },
            onPaired = onChanged,
        )
    }
    removing?.let { d ->
        val verb = if (d.canSelfManage) "Remove" else "Revoke"
        ConfirmDialog(
            title = "$verb ${d.name}?",
            text = removeText(d),
            confirmLabel = verb,
            destructive = true,
            onDismiss = { removing = null },
            onConfirm = {
                app.scope.launch {
                    val message = removeDock(client, d)
                    onChanged()
                    snack.showSnackbar(message)
                }
            },
        )
    }
    forgetting?.let { d ->
        ConfirmDialog(
            title = "Remove ${d.name} now?",
            text = "The Server stops waiting for this Dock and revokes it at once. Its token stops working.\n\nIf the Dock is still running it stays installed on its computer. Remove it there with sudo ruthless-dock-uninstall.",
            confirmLabel = "Remove now",
            destructive = true,
            onDismiss = { forgetting = null },
            onConfirm = {
                app.scope.launch {
                    val failure = attempt("Could not remove the Dock.") { client.delete("/api/admin/docks/${d.id}") }
                    onChanged()
                    snack.showSnackbar(if (failure == null) "${d.name} was removed." else "Could not remove the Dock.")
                }
            },
        )
    }
}

private fun removeText(d: DockDto): String = when {
    !d.canSelfManage ->
        "Its token stops working at once and it stops reporting tablets. A Dock can install apps on tablets over ADB, so revoke one you no longer trust.\n\n" +
            "This Dock is too old to uninstall itself, so its program stays on its computer. To remove it there, run sudo systemctl disable --now ruthless-dock. Update it once by hand and it can be removed from here next time."
    d.online ->
        "The Dock uninstalls itself from its computer now: it stops, removes its service and its files, and the Server forgets it. Tablets it set up keep their Guards. To use that computer again, add it as a new Dock."
    else ->
        "This Dock is offline. If it reconnects within 24 hours it uninstalls itself as above. If it does not, the Server forgets it after 24 hours, but its program stays on its computer.\n\n" +
            "On the Dock's computer you can remove it yourself any time with sudo ruthless-dock-uninstall."
}

/** Asks one online Dock to fetch the Dock program this Server hosts and restart on it, and follows the answer. Returns what to tell the user. */
private suspend fun updateDock(client: AdminClient, d: DockDto, serverVersion: Int): String {
    val started = try {
        AdminJson.decodeFromJsonElement(DockCommandStartedDto.serializer(), client.post("/api/admin/docks/${d.id}/update"))
    } catch (e: IOException) {
        return (e.apiError?.let { DockRules.UPDATE_PROBLEMS[it] }) ?: "Could not ask the Dock to update."
    }
    // The Dock downloads and checks the file, then acks, then restarts; follow the ack for a minute and a half.
    val c = client.awaitCommand(d.id, started.commandId, tries = 90) ?: return "${d.name} did not answer in time."
    return if (c.status == "done") "${d.name} is restarting on Dock v${started.version ?: serverVersion}." else c.detail ?: "${d.name} did not update."
}

/** Removes a Dock: a Dock that can manage itself uninstalls itself first; an older one is only revoked. Returns what to tell the user. */
private suspend fun removeDock(client: AdminClient, d: DockDto): String {
    val answer = try {
        if (d.canSelfManage) client.post("/api/admin/docks/${d.id}/remove") else client.delete("/api/admin/docks/${d.id}")
    } catch (e: IOException) {
        return (e.apiError?.let { DockRules.REMOVE_PROBLEMS[it] }) ?: if (d.canSelfManage) "Could not ask the Dock to remove itself." else "Could not revoke the Dock."
    }
    if (!d.canSelfManage) return "${d.name} revoked."
    val started = AdminJson.decodeFromJsonElement(DockCommandStartedDto.serializer(), answer)
    // The Server knows whether the Dock is connected now; the panel's online mark can lag a few minutes behind.
    if (!started.online) return "${d.name} is offline. It has 24 hours to reconnect and remove itself."
    // The Dock answers before it goes, and the Server forgets it at that moment; a failure shows here and the Dock stays.
    val c = client.awaitCommand(d.id, started.commandId, tries = 60) ?: return "${d.name} did not answer in time. It is still waiting for it."
    return if (c.status == "done") "${d.name} is removing itself from its computer." else c.detail ?: "${d.name} could not remove itself."
}

private enum class DockMode(val label: String, val text: String) {
    Run("Try it", "Runs the Dock from a folder called ruthless-dock in the current directory. Nothing is installed; stop it with Ctrl+C and delete the folder to remove it."),
    Install("Install", "Keeps the Dock in ~/.local/share/ruthless-dock and starts it on boot as a systemd service (asks for sudo). Linux with systemd only."),
}

/** Makes a one-time code and the two commands that carry it. The Dock that uses one shows up in the list and the dialog says so. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddDockDialog(known: Set<String>, nav: AdminNav, onDismiss: () -> Unit, onPaired: () -> Unit) {
    val client = rememberClient()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<DockCodeDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var paired by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(DockMode.Run) }
    var note by remember { mutableStateOf<String?>(null) }
    val before = remember { known }

    LaunchedEffect(Unit) {
        error = null
        try {
            code = AdminJson.decodeFromJsonElement(DockCodeDto.serializer(), client.post("/api/admin/docks/codes"))
        } catch (e: IOException) {
            error = (e.apiError?.let { DockRules.CODE_PROBLEMS[it] }) ?: if (e is AdminApiException) "Could not make a code." else e.readable()
        }
    }
    // While the code is on screen, watch for the Dock that uses it.
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        while (System.currentTimeMillis() <= c.expiresAt) {
            delay(2000)
            val now = try {
                client.loadDocks()
            } catch (_: IOException) {
                continue
            }
            if (now.docks.any { it.id !in before }) {
                code = null
                paired = true
                onPaired()
                return@LaunchedEffect
            }
        }
    }

    val current = code
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a Dock") },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    paired -> {
                        Text("The Dock is paired.", style = MaterialTheme.typography.bodyLarge)
                        Text("Tablets plugged into its computer show up on Home, where you can set them up.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    current == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Text("Making a code...")
                    }
                    else -> {
                        Text(
                            "Paste one command into a terminal on the computer that will hold the tablets' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Choice(DockMode.entries, mode, { it.label }, { mode = it })
                        Text(mode.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            SelectionContainer {
                                Text(if (mode == DockMode.Run) current.run else current.install, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                        Text(
                            "One use. The code expires ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(current.expiresAt))}. It will not be shown again.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (note != null) Text(note!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Waiting for the Dock to pair. This closes when it does.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                paired -> Button(onClick = { onDismiss(); nav.tab(Route.Home) }) { Text("Go to Home") }
                current != null -> Button(onClick = {
                    scope.launch {
                        val text = if (mode == DockMode.Run) current.run else current.install
                        val copied = try {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Dock command", text)))
                            true
                        } catch (_: Exception) {
                            false
                        }
                        note = if (copied) "Command copied." else "Could not copy. Select the command and copy it by hand."
                    }
                }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                    Text("Copy", Modifier.padding(start = 8.dp))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (paired) "Stay here" else if (current != null) "Done" else "Close") } },
    )
}
