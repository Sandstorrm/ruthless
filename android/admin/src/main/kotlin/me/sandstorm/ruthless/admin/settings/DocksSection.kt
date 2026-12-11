package me.sandstorm.ruthless.admin.settings

import android.content.ClipData
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import me.sandstorm.ruthless.admin.versionLabel
import me.sandstorm.ruthless.admin.ui.ExSpinner
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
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
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExErrorTonalButton
import me.sandstorm.ruthless.admin.ui.ExStrongBadge
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient

/**
 * Settings > Docks: the paired Docks and how to add one. Their tablets are on Home. Each Dock is a card of its own:
 * its name, version in big type and platform, chips (Removing, Out of date, Online) and the buttons it allows (Update,
 * Remove or Remove now).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DocksGroup(docks: LoadState<DocksDto>, serverUrlSet: Boolean, nav: AdminNav, onChanged: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val snack = LocalSnackbar.current
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<DockDto?>(null) }
    var forgetting by remember { mutableStateOf<DockDto?>(null) }
    var updating by remember { mutableStateOf(setOf<String>()) }
    val ready = (docks as? LoadState.Ready)?.value

    SettingsSection("Docks", Icons.Filled.Computer, Tone.Tertiary, modifier) {
        ConnectedGroup {
            row {
                RowText(
                    "Paired Docks",
                    "Computers with ADB access to the tablets, usually the one that charges them overnight. A Dock finds tablets that are plugged in and sets up new ones." +
                        if (serverUrlSet) "" else " Set the Server URL before adding one.",
                )
                ExButton(onClick = { adding = true }, enabled = serverUrlSet && ready != null, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(24.dp))
                    Text("Add a Dock", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
        }
        when (docks) {
            LoadState.Loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { ExSpinner() }
            is LoadState.Failed -> ConnectedGroup {
                row(onClick = onRetry) { RowText("Could not load the Docks", "${docks.message}. Tap to try again.") }
            }
            is LoadState.Ready -> {
                if (docks.value.docks.isEmpty()) ConnectedGroup { row { RowText("No Docks yet.", "Use Add a Dock.") } }
                for (d in docks.value.docks) {
                    androidx.compose.runtime.key(d.id) {
                        DockCard(
                            d,
                            serverVersion = docks.value.serverVersion,
                            busy = d.id in updating,
                            onUpdate = {
                                updating = updating + d.id
                                app.scope.launch {
                                    val message = updateDock(client, d, docks.value.serverVersion)
                                    updating = updating - d.id
                                    onChanged()
                                    snack.showSnackbar(message)
                                }
                            },
                            onRemove = { removing = d },
                            onForget = { forgetting = d },
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        AddDockSheet(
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

/** One Dock: a badge that turns while it is online, its name and version in big type, status chips, and what can be done. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockCard(d: DockDto, serverVersion: Int, busy: Boolean, onUpdate: () -> Unit, onRemove: () -> Unit, onForget: () -> Unit) {
    val outdated = DockRules.outdated(d, serverVersion)
    val removingNow = d.removalRequestedAt != null
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = rowColor(), contentColor = scheme.onSurface) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ExStrongBadge("dock ${d.id}", if (d.online) Tone.Tertiary else Tone.Neutral, size = 64.dp, spin = d.online) {
                    Icon(Icons.Filled.Computer, contentDescription = null, Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold)
                    d.platform?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant) }
                }
            }
            d.version?.let { Text("Dock v${versionLabel(it)}", style = MaterialTheme.typography.displaySmallEmphasized, fontWeight = FontWeight.Bold, color = scheme.tertiary) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip(if (d.online) "Online" else "Offline", if (d.online) ChipTone.Good else ChipTone.Neutral)
                if (outdated) StatusChip("Out of date", ChipTone.Warn)
                if (removingNow) StatusChip("Removing", ChipTone.Warn)
            }
            if (!d.online) Text("Last seen ${DockRules.ago(d.lastSeenAt, System.currentTimeMillis())}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            if (outdated && !d.canSelfManage) Text("Too old to update from here. Update it by hand once.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            if (removingNow) Text("Waiting for the Dock to remove itself.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            // The panel's buttons: Update when it is out of date, online and can update itself; Remove / Revoke, or Remove now once asked.
            if (outdated && d.canSelfManage && d.online && !removingNow && d.version != null) {
                ExButton(enabled = !busy, onClick = onUpdate, modifier = Modifier.fillMaxWidth()) {
                    if (busy) ExSpinner(Modifier.size(28.dp)) else Icon(Icons.Filled.Download, contentDescription = null, Modifier.size(24.dp))
                    Text("Update", Modifier.padding(start = 8.dp))
                }
            }
            ExErrorTonalButton(onClick = if (removingNow) onForget else onRemove, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.LinkOff, contentDescription = null, Modifier.size(24.dp))
                Text(if (removingNow) "Remove now" else if (d.canSelfManage) "Remove" else "Revoke", Modifier.padding(start = 8.dp))
            }
        }
    }
}

private fun removeText(d: DockDto): String = when {
    !d.canSelfManage ->
        "Its token stops working at once and it stops reporting tablets. A Dock can install apps on tablets over ADB, so revoke one you no longer trust.\n\n" +
            "This Dock is too old to uninstall itself, so its program stays on its computer. To remove it there, run sudo systemctl disable --now ruthless-dock. Update it once by hand and it can be removed from here next time."
    d.online ->
        "The Dock uninstalls itself from its computer now: it stops, removes its service and its files, and the Server forgets it. Tablets it set up keep their Guards. To use that computer again, add it as a new Dock."
    else ->
        "This Dock is offline. If it reconnects within 24 hours it uninstalls itself. If it does not, the Server forgets it after 24 hours, but its program stays on its computer.\n\n" +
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
    return if (c.status == "done") "${d.name} is restarting on Dock v${versionLabel(started.version ?: serverVersion)}." else c.detail ?: "${d.name} did not update."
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

/** Makes a one-time code and the two commands that carry it. The Dock that uses one shows up in the list and the sheet says so. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddDockSheet(known: Set<String>, nav: AdminNav, onDismiss: () -> Unit, onPaired: () -> Unit) {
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
    SettingsSheet(
        title = "Add a Dock",
        icon = Icons.Filled.Computer,
        onDismiss = onDismiss,
        actions = {
            when {
                paired -> ExButton(onClick = { onDismiss(); nav.tab(Route.Home) }, modifier = Modifier.fillMaxWidth()) { Text("Go to Home") }
                current != null -> ExButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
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
                    },
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, Modifier.size(24.dp))
                    Text("Copy", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
            ExTonalButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(if (paired) "Stay here" else if (current != null) "Done" else "Close") }
        },
    ) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            paired -> {
                Text("The Dock is paired.", style = MaterialTheme.typography.headlineSmallEmphasized, color = MaterialTheme.colorScheme.primary)
                Text("Tablets plugged into its computer show up on Home, where you can set them up.", style = MaterialTheme.typography.bodyLarge, color = muted)
            }
            error != null -> Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer) {
                Text(error!!, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
            }
            current == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ExSpinner()
                Text("Making a code...", style = MaterialTheme.typography.titleMedium)
            }
            else -> {
                Text(
                    "Paste one command into a terminal on the computer that will hold the tablets' USB cables. It downloads the Dock from this Server, checks it, and pairs with this one-time code.",
                    style = MaterialTheme.typography.bodyLarge, color = muted,
                )
                Choice(DockMode.entries, mode, { it.label }, { mode = it }, icon = { if (it == DockMode.Run) Icons.Filled.PlayArrow else Icons.Filled.SaveAlt })
                Text(mode.text, style = MaterialTheme.typography.bodyMedium, color = muted)
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    SelectionContainer {
                        Text(if (mode == DockMode.Run) current.run else current.install, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    }
                }
                Text(
                    "One use. The code expires ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(current.expiresAt))}. It will not be shown again.",
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                )
                note?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExSpinner(Modifier.size(32.dp))
                    Text("Waiting for the Dock to pair. This closes when it does.", style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
