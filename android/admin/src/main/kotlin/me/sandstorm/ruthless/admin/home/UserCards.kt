package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.Route
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.device.UserCard
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.pairing.PairingDialog
import me.sandstorm.ruthless.admin.ui.Avatar
import me.sandstorm.ruthless.admin.ui.rememberClient

/** The words for a dismissal: "Dismissed 1 problem." / "Dismissed 3 problems.". */
fun dismissedText(n: Int): String = if (n == 1) "Dismissed 1 problem." else "Dismissed $n problems."

/**
 * One User's card (the panel's `.card` on Home): avatar and name (opens the User's page), the "N flagged" chip that opens
 * their logs with Dismiss beside it, their devices, and a button to pair another.
 */
@Composable
fun UserSection(user: UserCard, nav: AdminNav, onChanged: () -> Unit, modifier: Modifier = Modifier) {
    var pairing by remember { mutableStateOf(false) }
    ElevatedCard(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open ${user.name}: policy and devices", role = Role.Button) { nav.open(Route.User(user.id)) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Avatar(user.name, size = 44.dp)
                Text(user.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (user.tamperFlags > 0) FlaggedRow(user, nav, onChanged)
            if (user.devices.isEmpty()) {
                Text("No devices yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in user.devices) DeviceRow(d, onChanged)
                }
            }
            OutlinedButton(onClick = { pairing = true }) {
                Icon(Icons.Filled.QrCode2, contentDescription = null, Modifier.size(18.dp))
                Text("Pair a device", Modifier.padding(start = 8.dp))
            }
        }
    }
    if (pairing) PairingDialog(user.id, user.name, onDismiss = { pairing = false }, onPaired = onChanged)
}

/** The log chain problems of a User: the chip opens their logs, Dismiss stops the alert (the flags stay on the record). */
@Composable
private fun FlaggedRow(user: UserCard, nav: AdminNav, onChanged: () -> Unit) {
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        StatusChip("${user.tamperFlags} flagged", ChipTone.Bad, onClick = { nav.tab(Route.Logs(user.id)) })
        TextButton(
            enabled = !busy,
            onClick = {
                scope.launch {
                    busy = true
                    try {
                        val res = AdminJson.decodeFromJsonElement(DismissResult.serializer(), client.post("/api/admin/logs/flags/dismiss", JsonObject(mapOf("userId" to JsonPrimitive(user.id)))))
                        toast(dismissedText(res.dismissed))
                        onChanged()
                    } catch (e: IOException) {
                        toast("Could not dismiss.")
                    }
                    busy = false
                }
            },
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("Dismiss", Modifier.padding(start = if (busy) 8.dp else 0.dp))
        }
    }
}

/** The panel's Add a User form: a name and a button. A name that exists answers 409 `name_taken`. */
@Composable
fun AddUserForm(onAdded: () -> Unit, modifier: Modifier = Modifier) {
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || busy) return
        scope.launch {
            busy = true
            try {
                client.post("/api/admin/users", JsonObject(mapOf("name" to JsonPrimitive(trimmed))))
                name = ""
                error = ""
                toast("Added $trimmed.")
                onAdded()
            } catch (e: AdminApiException) {
                error = if (e.status == 409) "A User with that name already exists." else "Could not add the User."
            } catch (e: IOException) {
                error = "Could not add the User."
            }
            busy = false
        }
    }

    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add a User", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(100); error = "" }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                isError = error.isNotEmpty(),
                supportingText = if (error.isNotEmpty()) ({ Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Button(onClick = ::submit, enabled = name.isNotBlank() && !busy) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp))
                Text("Add User", Modifier.padding(start = 8.dp))
            }
        }
    }
}
