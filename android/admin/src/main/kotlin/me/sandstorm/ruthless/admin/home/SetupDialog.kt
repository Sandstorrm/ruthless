package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExChoiceList
import me.sandstorm.ruthless.admin.ui.ExChoiceRow
import me.sandstorm.ruthless.admin.ui.ExSheet
import me.sandstorm.ruthless.admin.ui.ExSheetTitle
import me.sandstorm.ruthless.admin.ui.ExSoftField
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    ExSheet(onDismiss = onClose, dismissable = phase !is Phase.Working) { close ->
        ExSheetTitle(title, Tone.Tertiary) { Icon(Icons.Filled.TabletAndroid, contentDescription = null, Modifier.size(32.dp), tint = Tone.Tertiary.onContainer()) }
        when (val p = phase) {
            is Phase.Working -> {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Tone.Primary.container()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Text(
                        progress.ifEmpty { "Waiting for the Dock..." }, style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, color = Tone.Primary.onContainer(),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
                Muted(if (pairing) "The Dock pairs the Guard with the User. Keep the tablet plugged in." else "The Dock installs the Guard, makes it Device Owner and pairs it. Keep the tablet plugged in. This takes a minute or two.")
            }
            is Phase.Failed -> {
                ErrorBlock(p.detail)
                ExButton(onClick = { phase = Phase.Form }, Modifier.fillMaxWidth()) { Text("Try again", style = MaterialTheme.typography.titleMedium) }
                ExTonalButton(onClick = close, Modifier.fillMaxWidth()) { Text("Close") }
            }
            Phase.Form -> {
                Muted(
                    if (pairing) "The Guard is already on this tablet. The Dock pairs it with the User you choose, who then gets their policy."
                    else "The Dock installs the Guard on this tablet, makes it Device Owner and pairs it with the User you choose, who then gets their policy.",
                )
                ExSoftField(
                    value = deviceName, onValueChange = { deviceName = it.take(100) }, label = "Device name",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                )
                val options = users.map { it.id to it.name } + if (pairing) emptyList() else listOf("" to "New User...")
                if (options.isNotEmpty()) {
                    SheetLabel("User")
                    ExChoiceList(options, selected = { it.first == userId }, label = { it.second }, onSelect = { userId = it.first; replace = false }) { (id, name) ->
                        if (id.isEmpty()) {
                            ShapeBadge("new-user", Tone.Secondary, size = 40.dp) { Icon(Icons.Filled.PersonAdd, contentDescription = null, tint = Tone.Secondary.onContainer()) }
                        } else {
                            ShapeAvatar(name, size = 40.dp)
                        }
                    }
                }
                if (isNew) {
                    ExSoftField(
                        value = newName, onValueChange = { newName = it.take(100) }, label = "New User's name",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    )
                }
                if (existing.isNotEmpty() && !pairing) {
                    Muted("${user?.name} already has ${existing.joinToString(", ") { it.second }}.")
                    ExChoiceRow(listOf("Replace it", "Add as another"), if (replace) 0 else 1, onSelect = { replace = it == 0 }, Modifier.semantics { contentDescription = "Existing devices" })
                    if (replace) Muted("The old device is asked to remove its Guard once this one has paired. Its logs stay.")
                }
                if (error.isNotEmpty()) ErrorBlock(error)
                ExButton(onClick = ::submit, Modifier.fillMaxWidth(), enabled = !busy) {
                    if (busy) LoadingIndicator(Modifier.size(28.dp))
                    Text(if (pairing) "Pair device" else "Set up device", Modifier.padding(start = if (busy) 8.dp else 0.dp), style = MaterialTheme.typography.titleMedium)
                }
                ExTonalButton(onClick = close, Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
}

/** A failure in its own error-colored block. */
@Composable
private fun ErrorBlock(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetLabel(text: String) = Text(text, style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).semantics { heading() })

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
