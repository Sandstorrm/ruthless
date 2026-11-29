package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ShapeAvatar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.ShapeSpinner
import me.sandstorm.ruthless.admin.ui.SoftTextField
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.groupShape
import me.sandstorm.ruthless.admin.ui.onContainer

/** What was changed in the dialog; anything missing is what the device has now. */
internal data class DeviceDraft(val name: String? = null, val icon: String? = null, val userId: String? = null)

/**
 * The Settings tab. Name, type and User only edit the draft (the dialog's save bar saves or discards them together);
 * the Guard update and removal act at once.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SoftTextField(
            value = name,
            onValueChange = { onEdit(DeviceDraft(name = it.take(100))) },
            label = "Name",
            error = if (name.isBlank()) "A name is required" else null,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        )
        Group("Type") {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHigh) {
                DeviceKindPicker(icon, { onEdit(DeviceDraft(icon = it)) }, Modifier.padding(8.dp))
            }
        }
        Group("User", "Changing it moves the device and its logs.") {
            if (users == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ShapeSpinner() }
            } else {
                UserPicker(users, userId) { onEdit(DeviceDraft(userId = it)) }
            }
        }
        val guardTone = if (d.outdated) Tone.Tertiary else Tone.Neutral
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = scheme.surfaceContainerHigh) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val tone = if (guardTone == Tone.Neutral) Tone.Primary else guardTone
                    ShapeBadge("guard", tone, size = 56.dp) { Icon(Icons.Filled.Shield, contentDescription = null, tint = tone.onContainer()) }
                    Column(Modifier.weight(1f)) {
                        Text("Guard", style = MaterialTheme.typography.titleLargeEmphasized)
                        Text(guardText(d), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
                if (canUpdate) UpdateGuardButton(d.id, d.name, d.latestVersion!!, say, Modifier.fillMaxWidth())
            }
        }
        // Removal stands apart from the rest, in the error colors.
        Surface(Modifier.fillMaxWidth().padding(top = 16.dp), shape = RoundedCornerShape(32.dp), color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (pending) "Removal pending" else "Remove device", style = MaterialTheme.typography.titleLargeEmphasized)
                Text(
                    if (pending) "Waiting for it to remove its Guard." else "Its Guard uninstalls itself and the device leaves this User. Logs stay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (pending) ForgetDeviceButton(d.id, d.name, onForgotten, say, Modifier.fillMaxWidth())
                else RemoveDeviceButton(d.id, d.name, d.online, onDone = onChanged, say = say, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** A heading (with an optional line of explanation) over its controls. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Group(title: String, text: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

/** The Users as a connected list group: tap one to move the device there. The chosen one is filled and carries a check. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UserPicker(users: List<UserChoice>, selected: String, onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        users.forEachIndexed { i, u ->
            val on = u.id == selected
            val color by animateColorAsState(if (on) scheme.primaryContainer else scheme.surfaceContainerHigh, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "user")
            val shape = groupShape(i, users.size)
            Surface(Modifier.fillMaxWidth().clip(shape), shape = shape, color = color, contentColor = if (on) scheme.onPrimaryContainer else scheme.onSurface) {
                Row(
                    Modifier.selectable(selected = on, role = Role.RadioButton, onClick = { onPick(u.id) }).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ShapeAvatar(u.name, size = 44.dp)
                    Text(u.name, Modifier.weight(1f), style = if (on) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium)
                    if (on) Icon(Icons.Filled.CheckCircle, contentDescription = null, Modifier.size(28.dp), tint = scheme.primary)
                }
            }
        }
    }
}
