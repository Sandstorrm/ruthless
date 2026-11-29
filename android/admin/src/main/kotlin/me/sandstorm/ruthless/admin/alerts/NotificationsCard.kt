package me.sandstorm.ruthless.admin.alerts

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import me.sandstorm.ruthless.admin.settings.ConnectedGroup
import me.sandstorm.ruthless.admin.settings.ToggleRow
import me.sandstorm.ruthless.admin.settings.rowColor
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExErrorButton
import me.sandstorm.ruthless.admin.ui.ExStrongBadge
import me.sandstorm.ruthless.admin.ui.MotionOverride
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.accent
import me.sandstorm.ruthless.admin.settings.sectionColors
import me.sandstorm.ruthless.admin.ui.rememberTurn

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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    val tone = Tone.Secondary
    val (container, onContainer) = sectionColors(tone)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp), color = container, contentColor = onContainer) {
        Box(Modifier.fillMaxWidth()) {
            HeroShape(tone)
            Column(
                Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ExStrongBadge("bell", tone, size = 72.dp) {
                            Icon(
                                if (!enabled) Icons.Filled.NotificationsOff else if (allowed) Icons.Filled.NotificationsActive else Icons.Filled.Notifications,
                                contentDescription = null, Modifier.size(36.dp),
                            )
                        }
                        Text("Notifications", style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    Text(
                        "The Server tells this phone when something needs you. The app keeps a quiet notification while it listens.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                if (enabled) {
                    val step = permissionStep(allowed, settings.askedForPermission)
                    if (step != PermissionStep.Granted) {
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Not listening until notifications are allowed", style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold)
                                Text("Android is not letting Ruthless show notifications, so nothing arrives.", style = MaterialTheme.typography.bodyLarge)
                                ExErrorButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        if (step == PermissionStep.Ask) {
                                            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                ) { Text(if (step == PermissionStep.Ask) "Allow notifications" else "Open notification settings", style = MaterialTheme.typography.titleMediumEmphasized) }
                            }
                        }
                    } else {
                        ConnectionPanel(connection)
                    }
                }

                ConnectedGroup {
                    row { ToggleRow("Alerts", "Notify me about the things below", enabled, onChange = { settings.setEnabled(it) }) }
                    if (enabled) {
                        for (c in AlertCategory.entries) row { ToggleRow(c.label, c.description, c in categories, onChange = { settings.setCategory(c, it) }) }
                    }
                }

                if (enabled) {
                    ExButton(onClick = { AlertNotifier.postTest(context) }, enabled = allowed, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, Modifier.size(24.dp))
                        Text("Send test notification", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
            }
        }
    }
}

/** The hero shape turning behind the header. On its own, so only it recomposes as it turns. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.HeroShape(tone: Tone) {
    Blob(MaterialShapes.Cookie12Sided, 200.dp, tone.accent().copy(alpha = 0.18f), Alignment.TopEnd, 60.dp, (-72).dp, rememberTurn(60))
}

/**
 * The connection to the Server, large: a colored dot, what it says, and a wavy line that keeps moving while it is trying and
 * settles flat and full once it is listening.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectionPanel(state: AlertConnectionState) {
    val scheme = MaterialTheme.colorScheme
    val dot = when (state.link) {
        AlertLink.Connected -> scheme.primary
        AlertLink.Waiting -> scheme.error
        else -> scheme.outline
    }
    val text = AlertConnection.describe(state)
    val color by animateColorAsState(dot, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "link")
    val trying = state.link == AlertLink.Connecting || state.link == AlertLink.Waiting
    Surface(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Connection: $text" },
        shape = RoundedCornerShape(28.dp), color = rowColor(), contentColor = scheme.onSurface,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(14.dp).background(color, CircleShape))
                Text(text, style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
            }
            // An endless wave only while it is trying, and never when screenshots need a still screen.
            if (trying && !MotionOverride.still) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth(), color = color, trackColor = color.copy(alpha = 0.2f))
            } else {
                val progress by animateFloatAsState(
                    if (trying) 0.6f else if (state.link == AlertLink.Connected) 1f else 0f,
                    MaterialTheme.motionScheme.slowSpatialSpec(), label = "settle",
                )
                LinearWavyProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = color, trackColor = color.copy(alpha = 0.2f), waveSpeed = 0.dp)
            }
        }
    }
}
