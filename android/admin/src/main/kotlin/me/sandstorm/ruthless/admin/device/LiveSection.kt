package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.LiveBlobs
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.NoteCard
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.DockText
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import me.sandstorm.ruthless.admin.ui.ShapeSpinner

private const val POLL_APP_MS = 4_000L
private const val WATCH_PAUSE_MS = 1_500L
/** What was last in front of each device, so a popup opened again says it at once. */
private val lastFront = mutableMapOf<String, CurrentApp>()

/** The place of the picture before there is one: the shape of the screen it will show. */
private fun screenShape(phone: Boolean): Modifier =
    if (phone) Modifier.height(360.dp).aspectRatio(9f / 18f) else Modifier.fillMaxWidth().aspectRatio(16f / 10f)

/** The live tools while they cannot be used: still in sight, greyed, with the reason. */
@Composable
internal fun LiveOff(why: String, short: String, phone: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenFrame(phone, watching = false, off = short) {}
        ToolTile(on = false, enabled = false, onClick = {}, label = "Find it", icon = Icons.Filled.Notifications, modifier = Modifier.fillMaxWidth())
        Text(why, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/**
 * The live tools for one tablet (spec: Live tools): the app in front (read every few seconds while this is shown), Watch
 * (a screenshot after another until stopped, the dialog closes or one fails), Find it, and Quick sign in. Nothing is
 * stored: a screenshot lives in this composition. When it leaves, the sound is stopped and the picture dropped.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LiveSection(deviceId: String, name: String, canScreenshot: Boolean, needsUsage: Boolean, docked: Boolean, phone: Boolean, signIn: SignInState, say: (String) -> Unit, onLeave: () -> Unit) {
    val app = LocalAdmin.current
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    /** Null until the first answer, and when the tablet could not say. */
    var current by remember { mutableStateOf(lastFront[deviceId]) }
    var answered by remember { mutableStateOf(false) }
    var shot by remember { mutableStateOf<ImageBitmap?>(null) }
    var watching by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    val findingNow by rememberUpdatedState(finding)

    // The app in front, while this is shown.
    LaunchedEffect(deviceId) {
        while (true) {
            current = try {
                AdminJson.decodeFromJsonElement(CurrentApp.serializer(), client.post("/api/admin/devices/$deviceId/current-app")).also { lastFront[deviceId] = it }
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null
            }
            answered = true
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
        if (needsUsage) NoteCard(Icons.Filled.Info, "Which app is in front is not known. Plug this device into a Dock once to set that up.", beforeLink = onLeave)
        // The line is there from the first frame of the popup, so nothing drops in once it has opened.
        (frontText(current, needsUsage) ?: if (needsUsage) null else if (answered) "The screen is not known" else "Checking the screen…")?.let { front ->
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
        // Where the screen shows. The box itself starts and stops watching.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ScreenFrame(phone, watching, off = if (canScreenshot) null else "Screenshots not set up", picture = shot, name = name) { watching = !watching }
        }
        ToolTile(on = finding, enabled = true, onClick = { findIt(finding) }, label = if (finding) "Stop sound" else "Find it", icon = if (finding) Icons.Filled.NotificationsActive else Icons.Filled.Notifications, modifier = Modifier.fillMaxWidth())
        if (!canScreenshot) NoteCard(Icons.Filled.Info, "Screenshots are not set up on this device. Plug it into a Dock once to set them up.", beforeLink = onLeave)
        if (!signIn.enabled) {
            NoteCard(Icons.Filled.Info, "Quick sign in is off. Switch it on under Settings.")
        } else if (signIn.email != null || signIn.passwordSet) {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = scheme.surfaceContainerHigh) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick sign in", style = MaterialTheme.typography.titleLargeEmphasized)
                    if (docked) {
                        Text("Tap into the field on the device, then press the button." + if (canScreenshot) " Tap the screen above to see it first." else "", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        if (signIn.email != null) TypeSignInButton(deviceId, name, "email", say, Modifier.fillMaxWidth())
                        if (signIn.passwordSet) TypeSignInButton(deviceId, name, "password", say, Modifier.fillMaxWidth())
                    } else {
                        DockText("Typing needs the device in a Dock that is online.", MaterialTheme.typography.bodyMedium, scheme.onSurfaceVariant, before = onLeave)
                    }
                }
            }
        }
    }
}

/**
 * Where the device's screen shows. The box itself is the Watch control: it holds no button, only a small line saying what
 * a tap does. Before there is a picture it is about the shape of the screen.
 */
@Composable
private fun ScreenFrame(phone: Boolean, watching: Boolean, off: String?, picture: ImageBitmap? = null, name: String = "", onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // [off]: why it cannot be used, in a few words; the reason in full is written below it.
    val enabled = off == null
    val hint = off ?: when {
        watching -> if (picture != null) "Tap to stop" else null // The spinner says it is on its way.
        else -> if (picture != null) "Tap to watch again" else "Tap to watch"
    }
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(36.dp), color = scheme.surfaceContainerHighest,
        modifier = (if (picture != null) Modifier.fillMaxWidth() else screenShape(phone))
            .animateContentSize(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
            .semantics {
                liveRegion = LiveRegionMode.Polite
                if (hint == null) contentDescription = "Stop watching"
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (picture == null) LiveBlobs(moving = enabled, narrow = phone)
            Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                if (picture != null) {
                    Image(picture, contentDescription = "Screenshot of $name", contentScale = ContentScale.Fit, modifier = Modifier.heightIn(max = 460.dp).clip(RoundedCornerShape(28.dp)))
                }
                if (watching && picture == null && enabled) ShapeSpinner(Modifier.size(56.dp))
                hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center) }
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
