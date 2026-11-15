package me.sandstorm.ruthless.admin.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceCard
import me.sandstorm.ruthless.admin.device.DeviceRow
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader

/** The User's devices, set by [UserScreen] so the docking section does not fetch them a second time. */
internal val LocalUserDevices = compositionLocalOf<UserDevices?> { null }

/** The User's devices as the overview has them, and a way to reload them. */
internal class UserDevices(val devices: List<DeviceCard>, val reload: () -> Unit)

private val SMALL = 6.dp
private val LARGE = 28.dp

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

@Composable
private fun DockingStatusCard(userId: String) {
    val user = LocalUserDevices.current ?: return
    val detail = rememberLoader(userId) { getAs<UserDetail>("/api/admin/users/$userId") }
    val status = rememberLoader(userId) { getAs<DockingReply>("/api/admin/users/$userId/docking") }
    val on = (detail.state.value as? LoadState.Ready)?.value?.dockingOn == true
    val reply = (status.state.value as? LoadState.Ready)?.value
    if (!on) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Docking", style = MaterialTheme.typography.titleMedium)
        if (reply == null) {
            InlineLoaded(status) {}
            return@Column
        }
        val byDevice = reply.devices.filterNotNull().associateBy { it.deviceId }
        val canDock = user.devices.any { "docking" in it.features }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val items = buildList<@Composable (Modifier) -> Unit> {
                if (!canDock) add { m -> Note("No device of this User reports the docking capability yet. Update its Guard.", m) }
                if (user.devices.isEmpty()) add { m -> Note("No devices yet.", m) }
                for (d in user.devices) {
                    add { m -> DockingDevice(d, byDevice[d.id], user.reload, status.reload, m) }
                    for (p in byDevice[d.id]?.penalties.orEmpty()) add { m -> PenaltyRow(p, d.name, status.reload, m) }
                }
            }
            items.forEachIndexed { i, content ->
                val shape = RoundedCornerShape(
                    topStart = if (i == 0) LARGE else SMALL, topEnd = if (i == 0) LARGE else SMALL,
                    bottomStart = if (i == items.lastIndex) LARGE else SMALL, bottomEnd = if (i == items.lastIndex) LARGE else SMALL,
                )
                Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    content(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun DockingDevice(device: DeviceCard, status: DockingStatus?, onDeviceChanged: () -> Unit, onDockingChanged: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DeviceRow(device, onChanged = { onDeviceChanged(); onDockingChanged() })
        val last = status?.checks?.firstOrNull()
        val line = buildString {
            append(if (status?.dockedSince != null) "Docked since ${localTime(status.dockedSince)}" else "Not docked")
            if (last != null) append(" · Last deadline: ${checkResult(last.result)} (${localTime(last.deadlineAt)})")
        }
        Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DockingChoice(device, onDeviceChanged, onDockingChanged)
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

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Docking", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            SegmentedButton(selected = shown, onClick = { choose(true) }, enabled = !busy, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Default") }
            SegmentedButton(selected = !shown, onClick = { choose(false) }, enabled = !busy, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Exempt") }
        }
    }
}

@Composable
private fun PenaltyRow(p: DockingPenalty, deviceName: String, onChanged: () -> Unit, modifier: Modifier) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var busy by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(penaltyTitle(p, deviceName), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text("Applies on the day that starts ${p.day}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(
            enabled = !busy,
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
        ) { Text("Take back") }
    }
}
