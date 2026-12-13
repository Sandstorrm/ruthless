package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import me.sandstorm.ruthless.admin.ui.ConnectedChoice
import me.sandstorm.ruthless.admin.ui.DialogFrame
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.HeroBackdrop
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.ViewSlide
import me.sandstorm.ruthless.admin.ui.fadingEdges
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberToast
import me.sandstorm.ruthless.admin.ui.NoteCard
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.CompositionLocalProvider
import me.sandstorm.ruthless.admin.ui.LocalReturnHere
import me.sandstorm.ruthless.admin.ui.Reopen

private enum class SaveState { Idle, Saving, Error, Saved }

/**
 * What opens when a device tile is tapped: a bottom sheet. A header says which device it is and how it is doing. An online
 * device has two tabs: Live (the app in front, a screenshot while watching, find it, Quick sign in) and Settings (name,
 * type, which User it belongs to, the Guard, removal). Any other device only has Settings. The body is only composed while
 * the sheet is open, so nothing polls while it is closed.
 *
 * Name, type and User are edits like those of the policy screen: they change a draft, and the save bar saves or discards
 * them together. Closing the sheet drops them. A sheet covers the app's snackbar, so it has one of its own.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeviceDialog(device: DeviceCard, onClose: () -> Unit, onChanged: () -> Unit, startTab: Int? = null) {
    val d = device
    val app = LocalAdmin.current
    val client = rememberClient()
    val outer = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val host = remember { SnackbarHostState() }
    val toast = rememberToast(host)

    val live = d.online && d.removalRequestedAt == null && "current_app" in d.features
    // It always opens on Live, which says why when it has nothing to do, unless a Return toast reopens it elsewhere.
    var tab by remember { mutableIntStateOf(startTab ?: 0) }
    val noLive = when {
        d.removalRequestedAt != null -> "This device is being removed, so the live tools are off."
        !d.online -> "The device is offline. Watching the screen, Find it and Quick sign in work while it is online."
        else -> "This Guard is too old for the live tools. Update the Guard app on the device."
    }
    // The same in a few words, for the empty screen.
    val noLiveShort = when {
        d.removalRequestedAt != null -> "Being removed"
        !d.online -> "Device offline"
        else -> "Guard needs an update"
    }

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

    val heroTone = if (d.online) deviceTone(d) else Tone.Secondary

    CompositionLocalProvider(LocalReturnHere provides Reopen("device:${d.id}", d.name, mapOf("tab" to tab.toString()))) {
    DialogFrame(onDismiss = onClose, snackbar = host) { close ->
        val scroll = rememberScrollState()
        Column(
            Modifier.weight(1f, fill = false).fadingEdges(scroll).verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The hero: the device on its own shape, big, with its state chips, on the color of that state.
            HeroBackdrop(heroTone, Modifier.fillMaxWidth(), corner = 36.dp) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        DeviceIconBadge(d, size = 80.dp, onHero = true)
                        Box(Modifier.weight(1f))
                        IconButton(onClick = close) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = heroTone.onContainer()) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(d.name, style = MaterialTheme.typography.headlineMediumEmphasized, color = heroTone.onContainer())
                        Text(deviceDialogFacts(d).replace(" · ", "\u00a0· "), style = MaterialTheme.typography.bodyMedium, color = heroTone.onContainer().copy(alpha = 0.8f))
                    }
                    DeviceChips(d, withBattery = true)
                }
            }
            d.notice?.let { NoteCard(Icons.Filled.Info, it, beforeLink = onClose) }
            ConnectedChoice(listOf("Live", "Settings"), tab, { tab = it })
            ViewSlide(tab) { shown ->
                if (shown == 0) {
                    if (live) LiveSection(d.id, d.name, canScreenshot = "screenshot" in d.features, needsUsage = "usage_access" in d.needsDock, docked = d.docked, phone = d.icon == "phone", signIn = signIn, say = toast, onLeave = onClose)
                    else LiveOff(noLive, noLiveShort, phone = d.icon == "phone")
                } else {
                    if (d.needsDock.isNotEmpty() && d.removalRequestedAt == null) {
                        NoteCard(Icons.Filled.Info, "Needs a Dock: it was set up without one, and is still missing ${needsText(d.needsDock)}. Plug it into a Dock once and tap Allow if it asks.", beforeLink = onClose)
                    }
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
        }
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            dirty || state == SaveState.Saving || state == SaveState.Error,
            enter = expandVertically(motion.defaultSpatialSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.85f) + fadeIn(motion.defaultEffectsSpec()),
            exit = shrinkVertically(motion.fastSpatialSpec()) + scaleOut(motion.fastSpatialSpec(), targetScale = 0.85f) + fadeOut(motion.fastEffectsSpec()),
        ) {
            SaveBar(saving = state == SaveState.Saving, error = state == SaveState.Error, onDiscard = { draft = DeviceDraft(); state = SaveState.Idle }, onSave = { save() })
        }
    }
    }
}

/** The unsaved-changes bar of the sheet: a floating tonal pill that springs in at the bottom, with Discard and Save. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SaveBar(saving: Boolean, error: Boolean, onDiscard: () -> Unit, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (error) scheme.errorContainer else scheme.primaryContainer
    val fg = if (error) scheme.onErrorContainer else scheme.onPrimaryContainer
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(36.dp), color = bg, contentColor = fg, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (error) "Could not save" else if (saving) "Saving" else "Unsaved changes",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                ExTextButton(onClick = onDiscard, enabled = !saving) { Text("Discard", color = fg) }
                ExButton(onClick = onSave, enabled = !saving) { Text("Save") }
            }
        }
    }
}
