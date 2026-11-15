package me.sandstorm.ruthless.admin.device

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.rememberClient

private const val POLL_APP_MS = 4_000L
private const val WATCH_PAUSE_MS = 1_500L

/**
 * The live tools for one tablet (spec: Live tools): the app in front (read every few seconds while this is shown), Watch
 * (a screenshot after another until stopped, the dialog closes or one fails), Find it, and Quick sign in. Nothing is
 * stored: a screenshot lives in this composition. When it leaves, the sound is stopped and the picture dropped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiveSection(deviceId: String, name: String, canScreenshot: Boolean, docked: Boolean, signIn: SignInState, say: (String) -> Unit) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    /** Null until the first answer, and when the tablet could not say. */
    var current by remember { mutableStateOf<CurrentApp?>(null) }
    var shot by remember { mutableStateOf<ImageBitmap?>(null) }
    var watching by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    val findingNow by rememberUpdatedState(finding)

    // The app in front, while this is shown.
    LaunchedEffect(deviceId) {
        while (true) {
            current = try {
                AdminJson.decodeFromJsonElement(CurrentApp.serializer(), client.post("/api/admin/devices/$deviceId/current-app"))
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null
            }
            delay(POLL_APP_MS)
        }
    }

    // When this goes away: stop the sound. The app's scope outlives the dialog.
    DisposableEffect(deviceId) {
        onDispose {
            if (findingNow) app.scope.launch { runCatching { client.post("/api/admin/devices/$deviceId/find-it?stop=1") } }
        }
    }

    suspend fun takeShot(): Boolean = try {
        shot = Screenshot.take(app.session, deviceId)
        true
    } catch (e: IOException) {
        say(e.liveWhy("Could not get a screenshot."))
        false
    }

    // Watch: one screenshot after another until stopped, the dialog closes, or one fails.
    LaunchedEffect(watching) {
        if (!watching) return@LaunchedEffect
        while (true) {
            if (!takeShot()) break
            delay(WATCH_PAUSE_MS)
        }
        watching = false
    }

    fun findIt(stop: Boolean) {
        scope.launch {
            try {
                client.post("/api/admin/devices/$deviceId/find-it" + if (stop) "?stop=1" else "")
                finding = !stop
            } catch (e: IOException) {
                say(e.liveWhy("Could not play the sound."))
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        frontText(current)?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        shot?.let {
            Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                Image(it, contentDescription = "Screenshot of $name", contentScale = ContentScale.Fit, modifier = Modifier.heightIn(max = 420.dp).padding(4.dp))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleButton(on = watching, enabled = canScreenshot, onClick = { watching = !watching }, label = if (watching) "Stop watching" else "Watch", icon = if (watching) Icons.Filled.VisibilityOff else Icons.Filled.Visibility)
            ToggleButton(on = finding, enabled = true, onClick = { findIt(finding) }, label = if (finding) "Stop sound" else "Find it", icon = if (finding) Icons.Filled.NotificationsActive else Icons.Filled.Notifications)
        }
        if (!canScreenshot) Text("Screenshots are not set up on this tablet yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!signIn.enabled) {
            Text("Quick sign in is off. Switch it on under Settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (signIn.email != null || signIn.passwordSet) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Quick sign in", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (docked) {
                    Text("Tap into the field on the tablet, then press the button. Use Watch to see it first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (signIn.email != null) TypeSignInButton(deviceId, name, "email", say)
                        if (signIn.passwordSet) TypeSignInButton(deviceId, name, "password", say)
                    }
                } else {
                    Text("Typing needs the tablet in a Dock that is online.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** A tool button that is tonal while it is on (watching, sounding). */
@Composable
private fun ToggleButton(on: Boolean, enabled: Boolean, onClick: () -> Unit, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
    if (on) FilledTonalButton(onClick = onClick, enabled = enabled) { content() } else OutlinedButton(onClick = onClick, enabled = enabled) { content() }
}
