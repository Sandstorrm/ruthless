package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.NoteCard
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.ShapeSpinner
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient

private const val POLL_APP_MS = 4_000L
private const val WATCH_PAUSE_MS = 1_500L

/**
 * The live tools for one tablet (spec: Live tools): the app in front (read every few seconds while this is shown), Watch
 * (a screenshot after another until stopped, the dialog closes or one fails), Find it, and Quick sign in. Nothing is
 * stored: a screenshot lives in this composition. When it leaves, the sound is stopped and the picture dropped.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        frontText(current)?.let { front ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ShapeBadge("front", Tone.Primary, size = 56.dp) { Icon(Icons.Filled.Apps, contentDescription = null, tint = Tone.Primary.onContainer()) }
                    Column(Modifier.weight(1f)) {
                        Text("On screen now", style = MaterialTheme.typography.labelLarge)
                        Text(front, style = MaterialTheme.typography.headlineSmallEmphasized)
                    }
                }
            }
        }
        // The big rounded frame of the Watch view: the loading shape until the first picture arrives.
        if (watching || shot != null) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(scheme.surfaceContainerHighest)
                    .animateContentSize(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
                    .semantics { liveRegion = LiveRegionMode.Polite },
                contentAlignment = Alignment.Center,
            ) {
                val picture = shot
                if (picture != null) {
                    Image(
                        picture, contentDescription = "Screenshot of $name", contentScale = ContentScale.Fit,
                        modifier = Modifier.padding(10.dp).heightIn(max = 460.dp).clip(RoundedCornerShape(28.dp)),
                    )
                } else {
                    Column(Modifier.padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ShapeSpinner(Modifier.size(72.dp))
                        Text("Waiting for the picture", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ToolTile(on = watching, enabled = canScreenshot, onClick = { watching = !watching }, label = if (watching) "Stop watching" else "Watch", icon = if (watching) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, modifier = Modifier.weight(1f))
            ToolTile(on = finding, enabled = true, onClick = { findIt(finding) }, label = if (finding) "Stop sound" else "Find it", icon = if (finding) Icons.Filled.NotificationsActive else Icons.Filled.Notifications, modifier = Modifier.weight(1f))
        }
        if (!canScreenshot) NoteCard(Icons.Filled.Info, "Screenshots are not set up on this tablet yet.")
        if (!signIn.enabled) {
            NoteCard(Icons.Filled.Info, "Quick sign in is off. Switch it on under Settings.")
        } else if (signIn.email != null || signIn.passwordSet) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = scheme.surfaceContainerHigh) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick sign in", style = MaterialTheme.typography.titleLargeEmphasized)
                    if (docked) {
                        Text("Tap into the field on the tablet, then press the button. Use Watch to see it first.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        if (signIn.email != null) TypeSignInButton(deviceId, name, "email", say, Modifier.fillMaxWidth())
                        if (signIn.passwordSet) TypeSignInButton(deviceId, name, "password", say, Modifier.fillMaxWidth())
                    } else {
                        Text("Typing needs the tablet in a Dock that is online.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** A big tool tile that stays filled and turns rounder while it is on (watching, sounding). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ToolTile(on: Boolean, enabled: Boolean, onClick: () -> Unit, label: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    ToggleButton(
        checked = on,
        onCheckedChange = { onClick() },
        enabled = enabled,
        modifier = modifier.heightIn(min = 112.dp),
        shapes = ToggleButtonShapes(shape = RoundedCornerShape(32.dp), pressedShape = RoundedCornerShape(18.dp), checkedShape = RoundedCornerShape(56.dp)),
        colors = ToggleButtonDefaults.colors(
            containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer, checkedContainerColor = scheme.primary, checkedContentColor = scheme.onPrimary,
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(label, style = MaterialTheme.typography.titleMediumEmphasized, textAlign = TextAlign.Center)
        }
    }
}
