package me.sandstorm.ruthless.admin.user

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceCard
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.GroupGap
import me.sandstorm.ruthless.admin.ui.GroupItem
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.SectionTitle
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn

/** The User's devices, set by [UserScreen] so the docking section does not fetch them a second time. */
internal val LocalUserDevices = compositionLocalOf<UserDevices?> { null }

/** The User's devices as the overview has them, and a way to reload them. */
internal class UserDevices(val devices: List<DeviceCard>, val reload: () -> Unit)

/** "14 Nov 2026, 21:00", in this phone's own time zone and language, as the panel writes it. */
internal fun localTime(ts: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts))

/**
 * Where each of the User's devices stands with the docking rule, while the rule is on for them (the saved policy has it): the
 * usual device tile, a line for docked since and how the last deadline went, its Default / Exempt choice (saved at once, as it
 * belongs to the device and not to the policy), and the penalties in force with Take back. Goes right after the policy section,
 * where the rule's own settings are.
 */
fun LazyListScope.userDockingSection(userId: String) {
    item(key = "docking-$userId", contentType = "docking") { DockingStatusCard(userId) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockingStatusCard(userId: String) {
    val user = LocalUserDevices.current ?: return
    val detail = rememberLoader(userId) { getAs<UserDetail>("/api/admin/users/$userId") }
    val status = rememberLoader(userId) { getAs<DockingReply>("/api/admin/users/$userId/docking") }
    val on = (detail.state.value as? LoadState.Ready)?.value?.dockingOn == true
    val reply = (status.state.value as? LoadState.Ready)?.value
    if (!on) return
    Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Docking")
        if (reply == null) {
            InlineLoaded(status) {}
            return@Column
        }
        val byDevice = reply.devices.filterNotNull().associateBy { it.deviceId }
        val canDock = user.devices.any { "docking" in it.features }
        if (!canDock) Note("No device of this User reports the docking capability yet. Update its Guard.")
        if (user.devices.isEmpty()) Note("No devices yet.")
        // Per device: its tile, then one connected group with where it stands, its rule choice and each penalty in force.
        user.devices.forEachIndexed { index, d ->
            key(d.id) {
                val penalties = byDevice[d.id]?.penalties.orEmpty()
                Column(Modifier.fillMaxWidth().springIn(index), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                    DeviceRow(d, onChanged = { user.reload(); status.reload() })
                    DockingDevice(d, byDevice[d.id], penalties.size + 1, user.reload, status.reload)
                    penalties.forEachIndexed { i, p -> key(p.id) { PenaltyRow(p, d.name, i + 1, penalties.size + 1, status.reload) } }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    ExpressiveCard(Modifier.fillMaxWidth()) { Text(text, style = MaterialTheme.typography.bodyLarge) }
}

/** Where one device stands: docked since (or not), how the last deadline went, and its rule choice. First item of its group. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockingDevice(device: DeviceCard, status: DockingStatus?, count: Int, onDeviceChanged: () -> Unit, onDockingChanged: () -> Unit) {
    val docked = status?.dockedSince
    val last = status?.checks?.firstOrNull()
    GroupItem(0, count) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(
                    if (docked != null) "Docked since ${localTime(docked)}" else "Not docked",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = if (docked != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                if (last != null) {
                    Text(
                        "Last deadline: ${checkResult(last.result)}\n${localTime(last.deadlineAt)}", style = MaterialTheme.typography.bodyMedium,
                        color = if (last.result == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            DockingChoice(device, onDeviceChanged, onDockingChanged)
        }
    }
}

/** Default (the rule applies to the device) or Exempt (left out, for a phone or a device that is travelling), saved at once. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockingChoice(device: DeviceCard, onDeviceChanged: () -> Unit, onDockingChanged: () -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    // Shown at once; the Server's answer replaces it when the data reloads.
    var shown by remember(device.dockingEnabled) { mutableStateOf(device.dockingEnabled) }
    var busy by remember { mutableStateOf(false) }

    fun choose(enabled: Boolean) {
        if (enabled == shown || busy) return
        scope.launch {
            busy = true
            val before = shown
            shown = enabled
            try {
                client.put("/api/admin/devices/${device.id}/docking", buildJsonObject { put("enabled", enabled) })
                scope.toast(snackbar, if (enabled) "The docking rule applies to ${device.name}." else "${device.name} is exempt from the docking rule.")
                onDeviceChanged()
                onDockingChanged()
            } catch (e: IOException) {
                shown = before
                scope.toast(snackbar, "Could not save.")
            } finally {
                busy = false
            }
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        listOf(true to "Default", false to "Exempt").forEachIndexed { i, (value, text) ->
            ToggleButton(
                checked = shown == value, onCheckedChange = { choose(value) }, enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                if (shown == value) Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                Text(text, style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PenaltyRow(p: DockingPenalty, deviceName: String, index: Int, count: Int, onChanged: () -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var busy by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    GroupItem(index, count, color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(p.id, Tone.Neutral, size = 48.dp) { Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.tertiary) }
                Column(Modifier.weight(1f)) {
                    Text(penaltyTitle(p, deviceName), style = MaterialTheme.typography.titleMediumEmphasized)
                    Text("Applies on the day that starts ${p.day}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Button(
                enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = scheme.onTertiaryContainer, contentColor = scheme.tertiaryContainer),
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            client.delete("/api/admin/penalties/${p.id}")
                            scope.toast(snackbar, "Penalty for $deviceName taken back.")
                            onChanged()
                        } catch (e: IOException) {
                            scope.toast(snackbar, "Could not take the penalty back.")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("Take back", style = MaterialTheme.typography.labelLargeEmphasized) }
        }
    }
}
