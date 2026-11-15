package me.sandstorm.ruthless.admin.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import me.sandstorm.ruthless.admin.ui.ErrorState
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoadingState
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenList
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader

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

@Composable
private fun UserPage(user: UserCard, nav: AdminNav, back: () -> Unit, reload: () -> Unit) {
    val online = user.devices.count { it.online }
    CompositionLocalProvider(LocalUserDevices provides UserDevices(user.devices, reload)) {
        Screen(title = user.name, subtitle = devicesSummary(user.devices.size, online), onBack = back) {
            ScreenList {
                item(key = "devices-title") { SectionTitle("Devices") }
                item(key = "devices") { DevicesCard(user, nav, reload) }
                item(key = "timers-title") { SectionTitle("Timers") }
                item(key = "timers") { TimersCard(user.id) }
                item(key = "policy-title") { SectionTitle("Policy") }
                userPolicySection(user.id)
                userDockingSection(user.id)
                item(key = "delete-title") { SectionTitle("Delete") }
                item(key = "delete") { DeleteUser(user, nav, reload) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DevicesCard(user: UserCard, nav: AdminNav, reload: () -> Unit) {
    var pairing by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (user.devices.isEmpty()) {
                Text("No devices yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            user.devices.forEach { d -> DeviceRow(d, onChanged = reload, showOs = true) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pairing = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text("Pair a device")
                }
                OutlinedButton(onClick = { nav.tab(Route.Logs(user.id)) }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text("Logs for ${user.name}")
                }
                if (user.tamperFlags > 0) {
                    AssistChip(
                        onClick = { nav.tab(Route.Logs(user.id)) },
                        label = { Text("${user.tamperFlags} flagged") },
                        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.errorContainer, labelColor = MaterialTheme.colorScheme.onErrorContainer),
                        border = null,
                    )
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
@OptIn(ExperimentalMaterial3Api::class)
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
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { open = true }, enabled = !blocked && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Delete ${user.name}")
            }
            if (blocked) {
                val who = if (devices == 1) "their device" else "their $devices devices"
                val which = if (devices == 1) "it" else "one"
                Text("Remove $who first: open $which above and choose Remove.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
