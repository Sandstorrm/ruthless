package me.sandstorm.ruthless.admin.user

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import me.sandstorm.ruthless.admin.ui.ConfirmDialog
import me.sandstorm.ruthless.admin.ui.EmptyState
import me.sandstorm.ruthless.admin.ui.ErrorCard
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
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.StatTile
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn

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
    val online = user.devices.count { it.online }
    CompositionLocalProvider(LocalUserDevices provides UserDevices(user.devices, reload)) {
        // No subtitle: the profile card carries the device counts, so the header does not say them twice.
        Screen(title = user.name, onBack = back) {
            BoxWithConstraints {
                val wide = maxWidth >= WIDE
                ScreenList {
                    item(key = "profile") { ProfileCard(user, online) }
                    if (wide) {
                        item(key = "devices-timers") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SectionTitle("Devices")
                                    DevicesSection(user, nav, reload)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SectionTitle("Timers")
                                    TimersCard(user.id)
                                }
                            }
                        }
                    } else {
                        item(key = "devices-title") { SectionTitle("Devices") }
                        item(key = "devices") { DevicesSection(user, nav, reload) }
                        item(key = "timers-title") { SectionTitle("Timers") }
                        item(key = "timers") { TimersCard(user.id) }
                    }
                    item(key = "policy-title") { SectionTitle("Policy") }
                    userPolicySection(user.id)
                    userDockingSection(user.id)
                    item(key = "delete-title") { SectionTitle("Delete") }
                    item(key = "delete") { DeleteUser(user, nav, reload, wide) }
                }
            }
        }
    }
}

/** The User at the top of the page: a big slowly turning avatar and the counts the header used to spell out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(user: UserCard, online: Int) {
    val summary = devicesSummary(user.devices.size, online)
    ExpressiveCard(Modifier.fillMaxWidth().springIn(0), tone = Tone.Secondary, corner = 40.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            // A ring of the page color keeps the avatar readable whatever tone its name gave it.
            Box(
                Modifier.size(136.dp).background(MaterialTheme.colorScheme.surface, CircleShape).semantics { contentDescription = "${user.name}: $summary" },
                contentAlignment = Alignment.Center,
            ) {
                ShapeAvatar(user.name, size = 112.dp, spin = true)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), maxItemsInEachRow = 3) {
                StatTile("${user.devices.size}", if (user.devices.size == 1) "Device" else "Devices", Tone.Secondary, Modifier.weight(1f))
                StatTile("$online", "Online", Tone.Primary, Modifier.weight(1f))
                if (user.tamperFlags > 0) StatTile("${user.tamperFlags}", "Flagged", Tone.Tertiary, Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DevicesSection(user: UserCard, nav: AdminNav, reload: () -> Unit) {
    var pairing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (user.devices.isEmpty()) {
            ExpressiveCard(Modifier.fillMaxWidth().springIn(1)) {
                Text("No devices yet.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        user.devices.forEachIndexed { i, d -> key(d.id) { DeviceRow(d, onChanged = reload, modifier = Modifier.springIn(i + 1), showOs = true) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExButton(onClick = { pairing = true }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Pair a device")
            }
            ExTonalButton(onClick = { nav.tab(Route.Logs(user.id)) }) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Logs for ${user.name}")
            }
            if (user.tamperFlags > 0) {
                Surface(
                    onClick = { nav.tab(Route.Logs(user.id)) }, shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(Modifier.padding(horizontal = 20.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text("${user.tamperFlags} flagged", style = MaterialTheme.typography.labelLargeEmphasized)
                    }
                }
            }
        }
    }
    if (pairing) PairingDialog(user.id, user.name, onDismiss = { pairing = false }, onPaired = reload)
}

/**
 * Deletes the User. One with devices cannot be deleted: their Guards would keep enforcing the last policy with no way to be
 * removed from the panel. Their devices are removed first (open a device, choose Remove), which uninstalls each Guard.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteUser(user: UserCard, nav: AdminNav, reload: () -> Unit, wide: Boolean) {
    val client = rememberClient()
    // The app's own scope: this page is gone the moment the User is, and the snackbar has to outlive it.
    val scope = LocalAdmin.current.scope
    val snackbar = LocalSnackbar.current
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val devices = user.devices.size
    val blocked = devices > 0
    ErrorCard(Modifier.fillMaxWidth().springIn(0)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge("delete-user", Tone.Neutral, size = 56.dp) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Delete this User", style = MaterialTheme.typography.titleLargeEmphasized)
                    if (blocked) {
                        val who = if (devices == 1) "their device" else "their $devices devices"
                        val which = if (devices == 1) "it" else "one"
                        Text("Remove $who first: open $which above and choose Remove.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("Deletes ${user.name}, their logs and their policy. It cannot be undone.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Button(
                onClick = { open = true }, enabled = !blocked && !busy,
                modifier = (if (wide) Modifier else Modifier.fillMaxWidth()).heightIn(min = 56.dp),
                shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.contentPaddingFor(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Delete ${user.name}")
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
