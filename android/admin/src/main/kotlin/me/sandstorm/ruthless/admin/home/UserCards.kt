package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.springPress
import me.sandstorm.ruthless.admin.ui.toneAt

/** The words for a dismissal: "Dismissed 1 problem." / "Dismissed 3 problems.". */
fun dismissedText(n: Int): String = if (n == 1) "Dismissed 1 problem." else "Dismissed $n problems."

/**
 * One User's card (the panel's `.card` on Home): a tonal card whose color follows [index], a big avatar and name (opens
 * the User's page), the "N flagged" chip that opens their logs with Dismiss beside it, their devices, and a button to
 * pair another.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UserSection(user: UserCard, nav: AdminNav, onChanged: () -> Unit, modifier: Modifier = Modifier, index: Int = 0) {
    var pairing by remember { mutableStateOf(false) }
    val tone = toneAt(index)
    val headerTap = remember { MutableInteractionSource() }
    ExpressiveCard(modifier.fillMaxWidth(), tone = tone, corner = 36.dp, contentPadding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.fillMaxWidth().springPress(headerTap).clip(RoundedCornerShape(28.dp))
                    .clickable(interactionSource = headerTap, indication = ripple(), onClickLabel = "Open ${user.name}: policy and devices", role = Role.Button) { nav.open(Route.User(user.id)) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ShapeAvatar(user.name, size = 56.dp, spin = user.devices.any { it.online })
                Text(user.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 2)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = tone.onContainer().copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
            }
            if (user.tamperFlags > 0) FlaggedRow(user, nav, onChanged)
            if (user.devices.isEmpty()) {
                Text("No devices yet.", style = MaterialTheme.typography.bodyLarge, color = tone.onContainer().copy(alpha = 0.8f))
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (d in user.devices) DeviceRow(d, onChanged)
                }
            }
            ExButton(onClick = { pairing = true }, Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.QrCode2, contentDescription = null, Modifier.size(20.dp))
                Text("Pair a device", Modifier.padding(start = 8.dp))
            }
        }
    }
    if (pairing) PairingDialog(user.id, user.name, onDismiss = { pairing = false }, onPaired = onChanged)
}

/** The log chain problems of a User: the chip opens their logs, Dismiss stops the alert (the flags stay on the record). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FlaggedRow(user: UserCard, nav: AdminNav, onChanged: () -> Unit) {
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        StatusChip("${user.tamperFlags} flagged", ChipTone.Bad, onClick = { nav.tab(Route.Logs(user.id)) })
        ExTextButton(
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
            if (busy) LoadingIndicator(Modifier.size(24.dp))
            Text("Dismiss", Modifier.padding(start = if (busy) 8.dp else 0.dp))
        }
    }
}

/** The panel's Add a User form: a name and a button. A name that exists answers 409 `name_taken`. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    ExpressiveCard(modifier.fillMaxWidth(), corner = 36.dp, contentPadding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ShapeBadge("add-user", Tone.Primary, size = 52.dp) { Icon(Icons.Filled.Add, contentDescription = null, tint = Tone.Primary.onContainer()) }
                Text("Add a User", style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.semantics { heading() })
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(100); error = "" }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp), textStyle = MaterialTheme.typography.bodyLarge,
                isError = error.isNotEmpty(),
                supportingText = if (error.isNotEmpty()) ({ Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            ExButton(onClick = ::submit, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !busy) {
                if (busy) LoadingIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary)
                else Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(20.dp))
                Text("Add User", Modifier.padding(start = 8.dp))
            }
        }
    }
}
