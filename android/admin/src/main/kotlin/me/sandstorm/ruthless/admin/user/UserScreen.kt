package me.sandstorm.ruthless.admin.user

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.Route
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.device.Overview
import me.sandstorm.ruthless.admin.device.UserCard
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.pairing.PairingDialog
import me.sandstorm.ruthless.admin.policy.userPolicySection
import me.sandstorm.ruthless.admin.ui.ColorCard
import me.sandstorm.ruthless.admin.ui.ConfirmDialog
import me.sandstorm.ruthless.admin.ui.EmptyState
import me.sandstorm.ruthless.admin.ui.ErrorState
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoadingState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenList
import me.sandstorm.ruthless.admin.ui.SectionTitle
import me.sandstorm.ruthless.admin.ui.BigAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.toneAt
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn
import me.sandstorm.ruthless.admin.device.noUsage
import me.sandstorm.ruthless.admin.ui.OnReopen

/**
 * One User: their devices (pair another, open their logs), Timers, the policy editor with its docking status, and Delete.
 * Mirrors the panel's `/users/:id`. The data reloads when the Server says something changed.
 */
@Composable
fun UserScreen(userId: String, nav: AdminNav) {
    val overview = rememberLoader(userId) { getAs<Overview>("/api/admin/overview") }
    val back = { if (!nav.back()) nav.tab(Route.Home) }
    when (val s = overview.state.value) {
        LoadState.Loading -> Screen(title = "User", onBack = back) { LoadingState() }
        is LoadState.Failed -> Screen(title = "User", onBack = back) { ErrorState(s.message, overview.reload) }
        is LoadState.Ready -> {
            val user = s.value.users.firstOrNull { it.id == userId }
            if (user == null) {
                Screen(title = "User", onBack = back) { EmptyState("User not found", "They may have been deleted.") }
            } else {
                UserPage(user, nav, back, overview.reload)
            }
        }
    }
}

/** From this width the Devices and Timers sections sit side by side. */
private val WIDE = 840.dp

@Composable
private fun UserPage(user: UserCard, nav: AdminNav, back: () -> Unit, reload: () -> Unit) {
    CompositionLocalProvider(LocalUserDevices provides UserDevices(user.devices, reload)) {
        // No subtitle: the tiles below carry the device counts, so the header does not say them twice.
        Screen(title = user.name, onBack = back) {
            BoxWithConstraints(Modifier.imePadding()) {
                val wide = maxWidth >= WIDE
                ScreenList {
                    if (wide) {
                        item(key = "top") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ProfileTiles(user, nav)
                                    SectionTitle("Devices")
                                    DevicesSection(user, nav, reload)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SectionTitle("Timers")
                                    TimersCard(user.id, noUsage(user.devices)) { UserTimeout(user, reload) }
                                }
                            }
                        }
                    } else {
                        item(key = "profile") { ProfileTiles(user, nav) }
                        item(key = "devices-title") { SectionTitle("Devices") }
                        item(key = "devices") { DevicesSection(user, nav, reload) }
                        item(key = "timers-title") { SectionTitle("Timers") }
                        item(key = "timers") { TimersCard(user.id, noUsage(user.devices)) { UserTimeout(user, reload) } }
                    }
                    item(key = "policy-title") { SectionTitle("Policy") }
                    userPolicySection(user.id)
                    userDockingSection(user.id)
                    item(key = "delete-title") { SectionTitle("Delete") }
                    item(key = "delete") { DeleteUser(user, nav, reload) }
                }
            }
        }
    }
}

/** Locks the User's devices, and unlocks them. */
@Composable
private fun UserTimeout(user: UserCard, reload: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    TimeoutCard(
        "/api/admin/users/${user.id}/timeout", user.devices,
        say = { scope.toast(snackbar, it) }, onChanged = reload,
    )
}

/**
 * The User at the top of the page: their shape, large and slowly turning, beside two color blocks with the device counts, and
 * under them a red pill with the flagged events when there are any (it opens their logs).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileTiles(user: UserCard, nav: AdminNav) {
    val scheme = MaterialTheme.colorScheme
    val total = user.devices.size
    val online = user.devices.count { it.online }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val tone = toneAt(user.name.hashCode() and 0x7fffffff)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorCard(
                tone.container(), tone.onContainer(),
                Modifier.weight(1f).fillMaxHeight().springIn(0).semantics { contentDescription = "${user.name}: ${devicesSummary(total, online)}" },
                shape = RoundedCornerShape(40.dp), contentPadding = PaddingValues(12.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BigAvatar(user.name, 128.dp) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CountBlock("$total", if (total == 1) "device" else "devices", scheme.secondaryContainer, scheme.onSecondaryContainer, 1)
                // Lit up only while something is online, so the color says it at a glance.
                if (online > 0) CountBlock("$online", "online", scheme.primary, scheme.onPrimary, 2)
                else CountBlock("0", "online", scheme.surfaceContainerHighest, scheme.onSurfaceVariant, 2)
            }
        }
        if (user.tamperFlags > 0) {
            ColorCard(
                scheme.errorContainer, scheme.onErrorContainer, Modifier.fillMaxWidth().springIn(3),
                onClick = { nav.tab(Route.Logs(user.id)) }, shape = CircleShape, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.Warning, contentDescription = null)
                    Text("${user.tamperFlags} flagged", style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open the logs")
                }
            }
        }
    }
}

/** A big number and what it counts, side by side on a solid block. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CountBlock(value: String, label: String, container: Color, content: Color, index: Int) {
    ColorCard(container, content, Modifier.fillMaxWidth().springIn(index), shape = RoundedCornerShape(32.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(value, style = MaterialTheme.typography.displayMediumEmphasized, modifier = Modifier.alignByBaseline())
            Text(label, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DevicesSection(user: UserCard, nav: AdminNav, reload: () -> Unit) {
    var pairing by remember { mutableStateOf(false) }
    var pairingStart by remember { mutableStateOf(emptyMap<String, String>()) }
    OnReopen("pair:${user.id}") { was -> pairingStart = was; pairing = true }
    Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (user.devices.isEmpty()) {
            ExpressiveCard(Modifier.fillMaxWidth().springIn(1)) {
                Text("No devices yet.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        user.devices.forEachIndexed { i, d -> key(d.id) { DeviceRow(d, onChanged = reload, modifier = Modifier.springIn(i + 1), showOs = true) } }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExButton(onClick = { pairing = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Pair a device", style = MaterialTheme.typography.titleMediumEmphasized)
            }
            ExTonalButton(onClick = { nav.tab(Route.Logs(user.id)) }, modifier = Modifier.semantics { contentDescription = "Logs for ${user.name}" }) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Logs", style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
    if (pairing) PairingDialog(user.id, user.name, start = pairingStart, onDismiss = { pairing = false; pairingStart = emptyMap() }, onPaired = reload)
}

/**
 * Deletes the User. One with devices cannot be deleted: their Guards would keep enforcing the last policy with no way to be
 * removed from the panel. Their devices are removed first (open a device, choose Remove), which uninstalls each Guard.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteUser(user: UserCard, nav: AdminNav, reload: () -> Unit) {
    val client = rememberClient()
    // The app's own scope: this page is gone the moment the User is, and the snackbar has to outlive it.
    val scope = LocalAdmin.current.scope
    val snackbar = LocalSnackbar.current
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val devices = user.devices.size
    val blocked = devices > 0
    val scheme = MaterialTheme.colorScheme
    ColorCard(scheme.errorContainer, scheme.onErrorContainer, Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge("delete-user", Tone.Neutral, size = 56.dp) { Icon(Icons.Filled.Delete, contentDescription = null, tint = scheme.error) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Delete this User", style = MaterialTheme.typography.titleLargeEmphasized)
                    if (blocked) {
                        val who = if (devices == 1) "their device" else "their $devices devices"
                        val which = if (devices == 1) "it" else "one"
                        Text("Remove $who first: open $which above and choose Remove.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("Their logs and policy go too. It cannot be undone.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Button(
                onClick = { open = true }, enabled = !blocked && !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.contentPaddingFor(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.error, contentColor = scheme.onError,
                    disabledContainerColor = scheme.onErrorContainer.copy(alpha = 0.12f), disabledContentColor = scheme.onErrorContainer.copy(alpha = 0.5f),
                ),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Delete ${user.name}", style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
    if (open) {
        ConfirmDialog(
            title = "Delete ${user.name}?",
            text = "This deletes ${user.name}, their logs and their policy. It cannot be undone.",
            confirmLabel = "Delete", destructive = true,
            onDismiss = { open = false },
            onConfirm = {
                scope.launch {
                    busy = true
                    try {
                        client.delete("/api/admin/users/${user.id}")
                        nav.tab(Route.Home)
                        scope.toast(snackbar, "Deleted ${user.name}.")
                    } catch (e: IOException) {
                        busy = false
                        if (e is AdminApiException && e.status == 409) {
                            scope.toast(snackbar, "${user.name} has devices again. Remove them first.")
                            reload()
                        } else {
                            scope.toast(snackbar, "Could not delete the User.")
                        }
                    }
                }
            },
        )
    }
}
