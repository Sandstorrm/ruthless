package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.DialogFrame
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberToast

private enum class SaveState { Idle, Saving, Error, Saved }

/**
 * What opens when a device tile is tapped. A header says which device it is and how it is doing. An online device has two
 * tabs: Live (the app in front, a screenshot while watching, find it, Quick sign in) and Settings (name, type, which User
 * it belongs to, the Guard, removal). Any other device only has Settings. The body is only composed while the dialog is
 * open, so nothing polls while it is closed.
 *
 * Name, type and User are edits like those of the policy screen: they change a draft, and the save bar saves or discards
 * them together. Closing the dialog drops them. A dialog covers the app's snackbar, so it has one of its own.
 */
@Composable
internal fun DeviceDialog(device: DeviceCard, onClose: () -> Unit, onChanged: () -> Unit) {
    val d = device
    val app = LocalAdmin.current
    val client = rememberClient()
    val outer = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val host = remember { SnackbarHostState() }
    val toast = rememberToast(host)

    val live = d.online && d.removalRequestedAt == null && "current_app" in d.features
    var tab by remember { mutableIntStateOf(0) }
    val showLive = live && tab == 0

    var draft by remember { mutableStateOf(DeviceDraft()) }
    var state by remember { mutableStateOf(SaveState.Idle) }
    var users by remember { mutableStateOf<List<UserChoice>?>(null) }
    var signIn by remember { mutableStateOf(SignInState()) }
    val name = draft.name ?: d.name
    val icon = draft.icon ?: d.icon
    val userId = draft.userId ?: d.userId
    val changed = name.trim() != d.name || icon != d.icon || userId != d.userId
    val dirty = changed && state != SaveState.Saved

    // Opening the dialog reads the Users and which of Quick sign in's email and password are saved.
    LaunchedEffect(Unit) {
        users = try {
            client.getAs<UserChoices>("/api/admin/users").users
        } catch (_: IOException) {
            emptyList()
        } catch (_: SerializationException) {
            emptyList()
        }
        try {
            signIn = client.getAs<SignInState>("/api/admin/settings/quick-sign-in")
        } catch (_: IOException) {
        } catch (_: SerializationException) {
        }
    }

    fun save() {
        scope.launch {
            if (name.isBlank()) {
                state = SaveState.Error
                return@launch
            }
            state = SaveState.Saving
            val body = buildJsonObject {
                if (name.trim() != d.name) put("name", name.trim())
                if (icon != d.icon) put("icon", icon)
                if (userId != d.userId) put("userId", userId)
            }
            try {
                client.patch("/api/admin/devices/${d.id}", body)
            } catch (e: IOException) {
                state = SaveState.Error
                return@launch toast(e.readable())
            }
            state = SaveState.Saved
            onChanged()
            if (userId != d.userId) {
                val to = users?.firstOrNull { it.id == userId }?.name
                onClose()
                app.scope.launch { outer.showSnackbar(if (to != null) "Moved ${name.trim()} to $to." else "Moved ${name.trim()}.") }
            } else {
                toast("Saved")
            }
        }
    }

    DialogFrame(onDismiss = onClose, snackbar = host) {
        Row(Modifier.padding(start = 24.dp, end = 8.dp, top = 20.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceIconBadge(d.icon)
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(deviceDialogFacts(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
        }
        DeviceChips(d, Modifier.padding(horizontal = 24.dp), withBattery = true)
        if (live) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                listOf("Live", "Settings").forEachIndexed { i, label ->
                    SegmentedButton(selected = tab == i, onClick = { tab = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (showLive) {
                LiveSection(d.id, d.name, canScreenshot = "screenshot" in d.features, docked = d.docked, signIn = signIn, say = toast)
            } else {
                DeviceSettings(
                    device = d, name = name, icon = icon, userId = userId, users = users,
                    onEdit = { change ->
                        draft = draft.copy(name = change.name ?: draft.name, icon = change.icon ?: draft.icon, userId = change.userId ?: draft.userId)
                        state = SaveState.Idle
                    },
                    say = toast, onChanged = onChanged,
                    onForgotten = {
                        onChanged()
                        onClose()
                        app.scope.launch { outer.showSnackbar("${d.name} was removed.") }
                    },
                )
            }
        }
        AnimatedVisibility(dirty || state == SaveState.Saving || state == SaveState.Error, enter = expandVertically(), exit = shrinkVertically()) {
            SaveBar(saving = state == SaveState.Saving, error = state == SaveState.Error, onDiscard = { draft = DeviceDraft(); state = SaveState.Idle }, onSave = { save() })
        }
    }
}

/** The unsaved-changes bar of the dialog: Discard and Save. */
@Composable
private fun SaveBar(saving: Boolean, error: Boolean, onDiscard: () -> Unit, onSave: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (error) "Could not save" else if (saving) "Saving" else "Unsaved changes",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
            )
            TextButton(onClick = onDiscard, enabled = !saving) { Text("Discard") }
            Button(onClick = onSave, enabled = !saving) { Text("Save") }
        }
    }
}
