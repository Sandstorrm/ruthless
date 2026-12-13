package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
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
import me.sandstorm.ruthless.admin.ui.ExSheet
import me.sandstorm.ruthless.admin.ui.ExSoftField
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberTurn
import me.sandstorm.ruthless.admin.ui.shapeFor
import me.sandstorm.ruthless.admin.ui.springPress
import me.sandstorm.ruthless.admin.ui.toneAt
import me.sandstorm.ruthless.admin.ui.OnReopen

/** The words for a dismissal: "Dismissed 1 problem." / "Dismissed 3 problems.". */
fun dismissedText(n: Int): String = if (n == 1) "Dismissed 1 problem." else "Dismissed $n problems."

/**
 * One User's block (the panel's `.card` on Home): a solid color block (the color follows [index]) with a big shape avatar
 * and name that opens the User's page, the "N flagged" chip with Dismiss beside it, their devices, and a button to pair
 * another. Buttons and the avatar use the block's colors swapped, so they stand out on every tone.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UserSection(user: UserCard, nav: AdminNav, onChanged: () -> Unit, modifier: Modifier = Modifier, index: Int = 0) {
    var pairing by remember { mutableStateOf(false) }
    var pairingStart by remember { mutableStateOf(emptyMap<String, String>()) }
    OnReopen("pair:${user.id}") { was -> pairingStart = was; pairing = true }
    val tone = toneAt(index)
    val block = tone.container()
    val ink = tone.onContainer()
    val headerTap = remember { MutableInteractionSource() }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(40.dp)).background(block).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().springPress(headerTap).clip(RoundedCornerShape(28.dp))
                .clickable(interactionSource = headerTap, indication = ripple(), onClickLabel = "Open ${user.name}: policy and devices", role = Role.Button) { nav.open(Route.User(user.id)) }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BlockAvatar(user.name, fill = ink, letter = block, spin = user.devices.any { it.online })
            Text(user.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, color = ink, maxLines = 2)
            Box(Modifier.size(48.dp).clip(CircleShape).background(ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = ink)
            }
        }
        if (user.tamperFlags > 0) FlaggedRow(user, nav, onChanged, ink)
        if (user.devices.isEmpty()) {
            Text(
                "No devices yet.", style = MaterialTheme.typography.titleMedium, color = ink,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ink.copy(alpha = 0.08f)).padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in user.devices) DeviceRow(d, onChanged)
            }
        }
        BlockButton(onClick = { pairing = true }, container = ink, content = block, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.QrCode2, contentDescription = null, Modifier.size(24.dp))
            Text("Pair a device", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
    if (pairing) PairingDialog(user.id, user.name, start = pairingStart, onDismiss = { pairing = false; pairingStart = emptyMap() }, onPaired = onChanged)
}

/** The name's letter on the shape its name picks, in colors the caller chooses so it shows on any block. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BlockAvatar(name: String, fill: Color, letter: Color, spin: Boolean, size: Dp = 64.dp) {
    val turn = if (spin) rememberTurn(24) else 0f
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { rotationZ = turn }.clip(shapeFor(name).toShape()).background(fill))
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, color = letter)
    }
}

/** A shape-morphing button in a color block's own pair of colors. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BlockButton(onClick: () -> Unit, container: Color, content: Color, modifier: Modifier = Modifier, enabled: Boolean = true, label: @Composable RowScope.() -> Unit) {
    Button(
        onClick = onClick, shapes = ButtonDefaults.shapes(), enabled = enabled, modifier = modifier.heightIn(min = 56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        content = label,
    )
}

/** The log chain problems of a User: the chip opens their logs, Dismiss stops the alert (the flags stay on the record). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FlaggedRow(user: UserCard, nav: AdminNav, onChanged: () -> Unit, ink: Color) {
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    FlowRow(
        Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        StatusChip("${user.tamperFlags} flagged", ChipTone.Bad, onClick = { nav.tab(Route.Logs(user.id)) })
        Button(
            enabled = !busy, shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.buttonColors(containerColor = ink.copy(alpha = 0.12f), contentColor = ink, disabledContainerColor = ink.copy(alpha = 0.08f), disabledContentColor = ink.copy(alpha = 0.6f)),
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
            if (busy) LoadingIndicator(Modifier.size(24.dp), color = ink)
            Text("Dismiss", Modifier.padding(start = if (busy) 8.dp else 0.dp))
        }
    }
}

/**
 * The panel's Add a User form, as a sheet the floating button opens: the avatar the name will get, a name, and a button.
 * A name that exists answers 409 `name_taken` and keeps the sheet open.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddUserSheet(onDismiss: () -> Unit, onAdded: () -> Unit) {
    val client = rememberClient()
    val toast = rememberToast()
    ExSheet(onDismiss) { close ->
        val scope = rememberCoroutineScope()
        var name by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }

        fun submit() {
            val trimmed = name.trim()
            if (trimmed.isEmpty() || busy) return
            scope.launch {
                busy = true
                try {
                    client.post("/api/admin/users", JsonObject(mapOf("name" to JsonPrimitive(trimmed))))
                    toast("Added $trimmed.")
                    onAdded()
                    close()
                } catch (e: AdminApiException) {
                    error = if (e.status == 409) "A User with that name already exists." else "Could not add the User."
                } catch (e: IOException) {
                    error = "Could not add the User."
                }
                busy = false
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // The shape and letter follow what is typed: the avatar this User will have.
            ShapeAvatar(name.trim().ifEmpty { "+" }, size = 72.dp)
            Text("Add a User", style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        }
        ExSoftField(
            value = name, onValueChange = { name = it.take(100); error = "" }, label = "Name", modifier = Modifier.focusRequester(focus),
            error = error.ifEmpty { null }, errorModifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        ExButton(onClick = ::submit, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !busy) {
            if (busy) LoadingIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Filled.PersonAdd, contentDescription = null, Modifier.size(24.dp))
            Text("Add User", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}
