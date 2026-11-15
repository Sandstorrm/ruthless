package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What was changed in the dialog; anything missing is what the device has now. */
internal data class DeviceDraft(val name: String? = null, val icon: String? = null, val userId: String? = null)

/**
 * The Settings tab. Name, type and User only edit the draft (the dialog's save bar saves or discards them together);
 * the Guard update and removal act at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceSettings(
    device: DeviceCard,
    name: String,
    icon: String,
    userId: String,
    users: List<UserChoice>?,
    onEdit: (DeviceDraft) -> Unit,
    say: (String) -> Unit,
    onChanged: () -> Unit,
    onForgotten: () -> Unit,
) {
    val d = device
    val canUpdate = d.outdated && d.latestVersion != null && d.removalRequestedAt == null
    val pending = d.removalRequestedAt != null
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { onEdit(DeviceDraft(name = it.take(100))) },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = name.isBlank(),
                    supportingText = if (name.isBlank()) ({ Text("A name is required") }) else null,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DEVICE_KINDS.forEach { kind ->
                            FilterChip(
                                selected = icon == kind,
                                onClick = { onEdit(DeviceDraft(icon = kind)) },
                                label = { Text(deviceKindLabel(kind)) },
                                leadingIcon = { Icon(deviceIcon(kind), contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text("User", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Changing it moves the device and its logs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (users == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) else UserPicker(users, userId) { onEdit(DeviceDraft(userId = it)) }
                }
                InfoRow(
                    title = "Guard",
                    text = guardText(d),
                ) { if (canUpdate) UpdateGuardButton(d.id, d.name, d.latestVersion, say) }
            }
        }
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)) {
            Column(Modifier.padding(16.dp)) {
                InfoRow(
                    title = if (pending) "Removal pending" else "Remove device",
                    text = if (pending) "Waiting for it to remove its Guard." else "Its Guard uninstalls itself and the device leaves this User. Logs stay.",
                ) {
                    if (pending) ForgetDeviceButton(d.id, d.name, onForgotten, say) else RemoveDeviceButton(d.id, d.name, d.online, onDone = onChanged, say = say)
                }
            }
        }
    }
}

/** A title and a line of explanation with a control beside it. */
@Composable
private fun InfoRow(title: String, text: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        control()
    }
}

/** The User dropdown. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun UserPicker(users: List<UserChoice>, selected: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val shown = users.firstOrNull { it.id == selected }?.name ?: ""
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = shown,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("User") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            users.forEach { u ->
                DropdownMenuItem(text = { Text(u.name) }, onClick = { expanded = false; onPick(u.id) })
            }
        }
    }
}
