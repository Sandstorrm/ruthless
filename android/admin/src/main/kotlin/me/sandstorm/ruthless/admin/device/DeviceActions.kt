package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import me.sandstorm.ruthless.admin.versionLabel
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.DangerConfirm
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExDangerButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient

/** A button's leading icon, or a small spinner while [busy]. */
@Composable
internal fun ButtonIcon(icon: ImageVector, busy: Boolean) {
    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
}

/**
 * Pushes the hosted Guard APK to one device now (the Server also does it by itself every minute). What happens is said
 * through [say], offline included.
 */
@Composable
internal fun UpdateGuardButton(deviceId: String, name: String, version: Int, say: (String) -> Unit, modifier: Modifier = Modifier) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ExTonalButton(enabled = !busy, modifier = modifier, onClick = {
        scope.launch {
            busy = true
            try {
                val started = try {
                    AdminJson.decodeFromJsonElement(StartedCommand.serializer(), client.post("/api/admin/devices/$deviceId/update"))
                } catch (e: AdminApiException) {
                    return@launch say(UPDATE_WHY[e.error] ?: "Could not ask the device to update.")
                } catch (e: IOException) {
                    return@launch say(e.readable())
                } catch (e: SerializationException) {
                    return@launch say("Could not ask the device to update.")
                }
                // The Guard acks as soon as the file is checked, then installs; follow that ack for a minute.
                val c = client.awaitCommand("/api/admin/devices/$deviceId/commands", started.commandId, 60)
                say(
                    when {
                        c == null -> "$name did not answer in time."
                        c.status == "done" -> "$name is installing Guard v${versionLabel(version)}."
                        else -> c.detail ?: "$name did not update."
                    },
                )
            } finally {
                busy = false
            }
        }
    }) {
        ButtonIcon(Icons.Filled.Download, busy)
        Text("Update", Modifier.padding(start = 8.dp))
    }
}

/**
 * Types the Quick sign in email or password, over ADB through the Dock, into whatever field is focused on the tablet.
 * The outcome is said through [say] (the dialog's own snackbar).
 */
@Composable
internal fun TypeSignInButton(deviceId: String, name: String, kind: String, say: (String) -> Unit, modifier: Modifier = Modifier) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val email = kind == "email"
    val noun = if (email) "email" else "password"
    ExButton(enabled = !busy, modifier = modifier, onClick = {
        scope.launch {
            busy = true
            try {
                val started = try {
                    AdminJson.decodeFromJsonElement(StartedCommand.serializer(), client.post("/api/admin/devices/$deviceId/type-$kind"))
                } catch (e: AdminApiException) {
                    return@launch say(TYPE_WHY[e.error] ?: "Could not ask the Dock to type the $noun.")
                } catch (e: IOException) {
                    return@launch say(e.readable())
                } catch (e: SerializationException) {
                    return@launch say("Could not ask the Dock to type the $noun.")
                }
                // Follow it until the Dock answers, for up to the 2 minutes the command lives.
                val c = started.dockId?.let { client.awaitCommand("/api/admin/docks/$it/commands", started.commandId, 90) }
                say(
                    when {
                        c == null -> "The Dock did not answer in time."
                        c.status == "done" -> "Typed the $noun on $name."
                        else -> c.detail ?: "The Dock could not type the $noun."
                    },
                )
            } finally {
                busy = false
            }
        }
    }) {
        ButtonIcon(if (email) Icons.Filled.Email else Icons.Filled.Keyboard, busy)
        Text(if (email) "Type email" else "Type password", Modifier.padding(start = 8.dp))
    }
}

/** Asks a device to remove its Guard. What happens next depends on whether it is online, and the dialog says which. */
@Composable
internal fun RemoveDeviceButton(deviceId: String, name: String, online: Boolean, onDone: () -> Unit, say: (String) -> Unit, modifier: Modifier = Modifier) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    ExDangerButton(onClick = { confirm = true }, modifier = modifier) {
        Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("Remove", Modifier.padding(start = 8.dp))
    }
    if (confirm) {
        DangerConfirm(
            title = "Remove $name?",
            icon = Icons.Filled.LinkOff,
            text = if (online) {
                "The Guard uninstalls itself now: it unblocks every app, gives up control of the device and asks the person holding it to confirm the uninstall. The device then leaves this User. Its logs stay."
            } else {
                "This device is offline. If it reconnects within 24 hours it removes its Guard. If it does not, the server forgets it after 24 hours and it leaves this User. Its logs stay either way.\n\nA device that was already removed on the device itself is forgotten the same way."
            },
            confirmLabel = "Remove",
            onDismiss = { confirm = false },
            onConfirm = {
                scope.launch {
                    try {
                        client.post("/api/admin/devices/$deviceId/remove")
                        say(if (online) "$name is removing its Guard." else "$name is offline. It has 24 hours to reconnect and remove its Guard.")
                        onDone()
                    } catch (_: IOException) {
                        say("Could not ask the device to remove itself.")
                    }
                }
            },
        )
    }
}

/** "Remove now" for a device whose removal is pending: stops waiting for it, for a tablet that was wiped, lost or will never reconnect. */
@Composable
internal fun ForgetDeviceButton(deviceId: String, name: String, onForgotten: () -> Unit, say: (String) -> Unit, modifier: Modifier = Modifier) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    ExDangerButton(onClick = { confirm = true }, modifier = modifier) {
        Text("Remove now")
    }
    if (confirm) {
        DangerConfirm(
            title = "Remove $name now?",
            icon = Icons.Filled.DeleteForever,
            text = "The server stops waiting for this device and forgets it at once. It leaves this User and its token stops working. Its logs stay.\n\n" +
                "If the device is still running and reconnects later it can no longer remove its Guard itself, so it keeps enforcing the last policy it got. Use this for a device that was wiped, lost or is never coming back.",
            confirmLabel = "Remove now",
            onDismiss = { confirm = false },
            onConfirm = {
                scope.launch {
                    try {
                        client.post("/api/admin/devices/$deviceId/forget")
                        onForgotten()
                    } catch (_: IOException) {
                        say("Could not remove the device.")
                    }
                }
            },
        )
    }
}
