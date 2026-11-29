package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.ConnectedChoice
import me.sandstorm.ruthless.admin.ui.DialogFrame
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.HeroBackdrop
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.onContainer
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        // The hero: the device on its own shape, big, with its state chips, on the color of that state.
        HeroBackdrop(deviceTone(d), Modifier.fillMaxWidth(), corner = 36.dp) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceIconBadge(d, size = 72.dp, onHero = true)
                    Column(Modifier.weight(1f).padding(end = 32.dp)) {
                        Text(d.name, style = MaterialTheme.typography.headlineSmallEmphasized, color = deviceTone(d).onContainer())
                        Text(deviceDialogFacts(d), style = MaterialTheme.typography.bodyMedium, color = deviceTone(d).onContainer().copy(alpha = 0.8f))
                    }
                }
                DeviceChips(d, withBattery = true)
            }
            IconButton(onClick = onClose, Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = deviceTone(d).onContainer())
            }
        }
        if (live) {
            ConnectedChoice(listOf("Live", "Settings"), tab, { tab = it }, Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp))
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp)) {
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
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            dirty || state == SaveState.Saving || state == SaveState.Error,
            enter = slideInVertically(motion.defaultSpatialSpec()) { it } + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.85f) + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutVertically(motion.fastSpatialSpec()) { it } + scaleOut(motion.fastSpatialSpec(), targetScale = 0.85f) + fadeOut(motion.fastEffectsSpec()),
        ) {
            SaveBar(saving = state == SaveState.Saving, error = state == SaveState.Error, onDiscard = { draft = DeviceDraft(); state = SaveState.Idle }, onSave = { save() })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
/** The unsaved-changes bar of the dialog: a floating tonal pill that springs in over the bottom, with Discard and Save. */
@Composable
private fun SaveBar(saving: Boolean, error: Boolean, onDiscard: () -> Unit, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (error) scheme.errorContainer else scheme.primaryContainer
    val fg = if (error) scheme.onErrorContainer else scheme.onPrimaryContainer
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(36.dp), color = bg, contentColor = fg, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (error) "Could not save" else if (saving) "Saving" else "Unsaved changes",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                )
                ExTextButton(onClick = onDiscard, enabled = !saving) { Text("Discard") }
                ExButton(onClick = onSave, enabled = !saving) { Text("Save") }
            }
        }
    }
}
