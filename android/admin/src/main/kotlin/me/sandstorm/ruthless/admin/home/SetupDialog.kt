package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.rememberClient

private sealed interface Phase {
    data object Form : Phase
    data class Working(val commandId: String, val dockId: String) : Phase
    data class Failed(val detail: String) : Phase
}

/**
 * Asks which User the tablet is for (or a new User's name), a device name, and whether to replace the User's existing
 * device; queues the setup (or, for a tablet whose Guard is already Device Owner, the pairing) and follows it to the end.
 * Shown while [target] is not null. [onChanged] runs when a setup finished so Home reads the new device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupDialog(target: TabletCard?, users: List<UserChoice>, onClose: () -> Unit, onChanged: () -> Unit) {
    if (target == null) return
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    val key = "${target.dockId}/${target.serial}"
    // A tablet whose Guard is already Device Owner is only paired, not set up.
    val pairing = target.needKind == TabletNeed.SetUp

    var phase by remember(key) { mutableStateOf<Phase>(Phase.Form) }
    var userId by remember(key) { mutableStateOf(target.known?.userId ?: users.firstOrNull()?.id ?: "") }
    var newName by remember(key) { mutableStateOf("") }
    var deviceName by remember(key) { mutableStateOf(target.known?.name ?: target.displayName) }
    var replace by remember(key) { mutableStateOf(target.known != null && !pairing) }
    var error by remember(key) { mutableStateOf("") }
    var busy by remember(key) { mutableStateOf(false) }
    var progress by remember(key) { mutableStateOf("") }

    val isNew = userId == "" && !pairing
    val user = users.firstOrNull { it.id == userId }
    val existing = user?.devices.orEmpty()
    val replaceIds = if (replace) replaceIds(user, target.known) else emptyList()

    // Follow the command until the Dock answers it.
    val working = phase as? Phase.Working
    LaunchedEffect(working) {
        if (working == null) return@LaunchedEffect
        progress = ""
        while (true) {
            delay(1500)
            try {
                val docks = AdminJson.decodeFromJsonElement(DocksPayload.serializer(), client.get("/api/admin/docks"))
                progress = docks.docks.firstOrNull { it.id == working.dockId }?.tablets?.firstOrNull { it.serial == target.serial }?.busy ?: ""
                val commands = AdminJson.decodeFromJsonElement(DockCommands.serializer(), client.get("/api/admin/docks/${working.dockId}/commands")).commands
                val c = commands.firstOrNull { it.id == working.commandId }
                if (c == null || c.status == "pending") continue
                if (c.status == "done") {
                    toast(if (pairing) "Device paired. The Guard is connecting." else "Device set up. Its Guard is paired.")
                    onClose()
                    onChanged()
                } else {
                    phase = Phase.Failed(c.detail ?: if (c.status == "expired") "The Dock did not pick it up in time." else "The Dock could not set the tablet up.")
                }
                return@LaunchedEffect
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // A blip: try again on the next beat.
            }
        }
    }

    fun submit() {
        if (isNew && newName.isBlank()) return run { error = "Give the new User a name." }
        if (pairing && userId.isEmpty()) return run { error = "Add a User first, then pair the device with them." }
        scope.launch {
            busy = true
            error = ""
            val name = deviceName.trim().ifEmpty { "Device" }
            val body = JsonObject(buildMap {
                if (isNew) put("newUserName", JsonPrimitive(newName.trim())) else put("userId", JsonPrimitive(userId))
                put("deviceName", JsonPrimitive(name))
                put("deviceIcon", JsonPrimitive("phone"))
                if (!pairing && replaceIds.isNotEmpty()) put("replaceDeviceIds", JsonArray(replaceIds.map { JsonPrimitive(it) }))
            })
            try {
                val res = client.post(tabletPath(target, if (pairing) "pair" else "setup"), body)
                phase = Phase.Working(res.jsonObject["commandId"]!!.jsonPrimitive.content, target.dockId)
            } catch (e: IOException) {
                error = setupErrorText(e, target)
            }
            busy = false
        }
    }

    val title = "${if (pairing) "Pair" else "Set up"} ${target.displayName}"
    AlertDialog(
        onDismissRequest = { if (phase !is Phase.Working) onClose() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val p = phase) {
                    is Phase.Working -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(progress.ifEmpty { "Waiting for the Dock..." }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        Muted(if (pairing) "The Dock pairs the Guard with the User. Keep the tablet plugged in." else "The Dock installs the Guard, makes it Device Owner and pairs it. Keep the tablet plugged in. This takes a minute or two.")
                    }
                    is Phase.Failed -> Text(p.detail, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    Phase.Form -> {
                        Muted(
                            if (pairing) "The Guard is already on this tablet. The Dock pairs it with the User you choose, who then gets their policy."
                            else "The Dock installs the Guard on this tablet, makes it Device Owner and pairs it with the User you choose, who then gets their policy.",
                        )
                        OutlinedTextField(
                            value = deviceName, onValueChange = { deviceName = it.take(100) }, label = { Text("Device name") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        )
                        val options = users.map { it.id to it.name } + if (pairing) emptyList() else listOf("" to "New User...")
                        var open by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
                            OutlinedTextField(
                                value = options.firstOrNull { it.first == userId }?.second ?: "", onValueChange = {}, readOnly = true, singleLine = true, label = { Text("User") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                            )
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                for ((id, label) in options) {
                                    DropdownMenuItem(text = { Text(label) }, onClick = { userId = id; replace = false; open = false })
                                }
                            }
                        }
                        if (isNew) {
                            OutlinedTextField(
                                value = newName, onValueChange = { newName = it.take(100) }, label = { Text("New User's name") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                            )
                        }
                        if (existing.isNotEmpty() && !pairing) {
                            Muted("${user?.name} already has ${existing.joinToString(", ") { it.second }}.")
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = "Existing devices" }) {
                                SegmentedButton(selected = replace, onClick = { replace = true }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Replace it") }
                                SegmentedButton(selected = !replace, onClick = { replace = false }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Add as another") }
                            }
                            if (replace) Muted("The old device is asked to remove its Guard once this one has paired. Its logs stay.")
                        }
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    }
                }
            }
        },
        confirmButton = {
            when (phase) {
                is Phase.Working -> {}
                is Phase.Failed -> Button(onClick = { phase = Phase.Form }) { Text("Try again") }
                Phase.Form -> Button(onClick = ::submit, enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Text(if (pairing) "Pair device" else "Set up device", Modifier.padding(start = if (busy) 8.dp else 0.dp))
                }
            }
        },
        dismissButton = {
            if (phase !is Phase.Working) TextButton(onClick = onClose) { Text(if (phase is Phase.Failed) "Close" else "Cancel") }
        },
    )
}

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
