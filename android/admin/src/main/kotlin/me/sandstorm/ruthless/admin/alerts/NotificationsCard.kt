package me.sandstorm.ruthless.admin.alerts

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/** What the card offers about the notification permission: nothing (it is granted), the Android dialog, or Android's settings page when the dialog was already refused. */
internal enum class PermissionStep { Granted, Ask, OpenSettings }

internal fun permissionStep(granted: Boolean, askedBefore: Boolean): PermissionStep = when {
    granted -> PermissionStep.Granted
    askedBefore -> PermissionStep.OpenSettings
    else -> PermissionStep.Ask
}

private tailrec fun Context.lifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.lifecycleOwner()
    else -> null
}

/**
 * Contract for Settings: the card that turns alerts on and off, asks for the notification permission, shows the connection to
 * the Server, switches each category and sends a test notification. Settings live in [AlertSettings].
 */
@Composable
fun NotificationsCard() {
    val context = LocalContext.current
    val settings = remember { AlertSettings.of(context) }
    val enabled by settings.enabled.collectAsState()
    val categories by settings.categories.collectAsState()
    val connection by AlertConnection.state.collectAsState()
    var allowed by remember { mutableStateOf(AlertNotifier.canNotify(context)) }

    // The permission can change in Android's settings while the app is behind: look again when it comes back.
    val owner = remember(context) { context.lifecycleOwner() }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = AlertNotifier.canNotify(context)
                if (now != allowed) {
                    allowed = now
                    AlertController.sync(context)
                }
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        settings.askedForPermission = true
        allowed = granted
        AlertController.sync(context)
    }

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Notifications", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The Server tells this phone when something needs you. The app keeps a quiet notification while it listens.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SwitchRow("Alerts", "Notify me about the things below", enabled) { settings.setEnabled(it) }

            if (enabled) {
                val step = permissionStep(allowed, settings.askedForPermission)
                if (step != PermissionStep.Granted) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Android is not letting Ruthless show notifications, so nothing arrives.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (step == PermissionStep.Ask) {
                            Button(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
                        } else {
                            Button(onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }) { Text("Open notification settings") }
                        }
                    }
                }
                ConnectionRow(connection, listening = allowed)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                for (c in AlertCategory.entries) SwitchRow(c.label, c.description, c in categories) { settings.setCategory(c, it) }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                OutlinedButton(
                    onClick = { AlertNotifier.postTest(context) },
                    enabled = allowed,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("Send test notification") }
            }
        }
    }
}

/** A row with a switch; the whole row toggles, and a screen reader reads it as one switch. */
@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ConnectionRow(state: AlertConnectionState, listening: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val (dot, text) = when {
        !listening -> scheme.outline to "Not listening until notifications are allowed"
        state.link == AlertLink.Connected -> scheme.primary to AlertConnection.describe(state)
        state.link == AlertLink.Waiting -> scheme.error to AlertConnection.describe(state)
        else -> scheme.outline to AlertConnection.describe(state)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = "Connection: $text" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(Modifier.size(10.dp), shape = CircleShape, color = dot) {}
        Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
}
