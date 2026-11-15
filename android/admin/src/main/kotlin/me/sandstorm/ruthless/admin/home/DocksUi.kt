package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.rememberClient

/**
 * Shows a message in the app's snackbar. It runs on the app's scope, so the message still shows when the dialog or card
 * that asked for it has already left the screen.
 */
@Composable
fun rememberToast(): (String) -> Unit {
    val app = LocalAdmin.current
    val snackbar = LocalSnackbar.current
    return remember(app, snackbar) { { text -> app.scope.launch { snackbar.showNow(text) } } }
}

/** Replaces whatever the snackbar shows with [text], instead of queueing behind it. */
suspend fun SnackbarHostState.showNow(text: String) {
    currentSnackbarData?.dismiss()
    showSnackbar(text)
}

/**
 * Asks a Dock to read its tablets again right now (the panel's refresh button). One press refreshes every tablet of that
 * Dock. [onDone] runs afterwards whatever the answer was, so the list is read again either way.
 */
@Composable
fun RefreshTabletButton(dockId: String, name: String, onDone: () -> Unit) {
    val client = rememberClient()
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    IconButton(
        onClick = {
            scope.launch {
                busy = true
                var message: String? = null
                try {
                    val res = AdminJson.decodeFromJsonElement(RefreshResult.serializer(), client.post("/api/admin/docks/$dockId/refresh"))
                    if (!res.refreshed) message = "The Dock did not answer for $name. It may be stuck: restart it on its computer."
                } catch (e: AdminApiException) {
                    message = if (e.error == "dock_offline") "The Dock is offline." else "Could not refresh."
                } catch (e: IOException) {
                    message = "Could not reach the Server."
                }
                busy = false
                onDone()
                message?.let(toast)
            }
        },
        enabled = !busy,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Icon(Icons.Filled.Refresh, contentDescription = "Refresh $name")
    }
}

/**
 * One tablet a Dock can see: what it is, what it needs, a button to read it again, and the button when it can be set
 * up. The whole card opens the setup when it can be started and the Dock is online.
 */
@Composable
fun TabletRow(
    tablet: TabletCard,
    dockName: String?,
    dockOnline: Boolean,
    onSetup: (TabletCard) -> Unit,
    onRefreshed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val need = tablet.needKind
    val chip = if (tablet.unpaired) Triple("Not paired", ChipTone.Info, false) else Triple(need.label, need.tone, need.pulse)
    val meta = tabletMeta(tablet, dockName)
    val note = when {
        need == TabletNeed.New -> null // A tablet that is simply ready needs no sentence: the badge says it is plugged in.
        need == TabletNeed.Busy -> tablet.busy
        tablet.unpaired -> "The Guard is installed, but this tablet is not paired with a User."
        else -> needText(need, tablet.accountTypes)
    }
    val clickable = tablet.startable && dockOnline
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Surface(Modifier.size(40.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                    Icon(Icons.Filled.TabletAndroid, contentDescription = null, modifier = Modifier.padding(8.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tablet.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!note.isNullOrEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                StatusChip(chip.first, chip.second, working = need == TabletNeed.Busy, pulse = chip.third)
                if (dockOnline) RefreshTabletButton(tablet.dockId, tablet.displayName, onRefreshed)
                if (need.canSetUp) Button(onClick = { onSetup(tablet) }, enabled = dockOnline) { Text("Set up device") }
                if (tablet.unpaired) Button(onClick = { onSetup(tablet) }, enabled = dockOnline) { Text("Pair device") }
                if (!dockOnline && tablet.startable) Text("This Dock is offline", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (clickable) {
        Surface(onClick = { onSetup(tablet) }, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, content = body)
    } else {
        Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, content = body)
    }
}

/** The text for a failed setup or pair request, as the panel words it. */
fun setupErrorText(e: Throwable, tablet: TabletCard): String {
    if (e !is AdminApiException) return "Could not start the setup."
    return when (e.error) {
        "name_taken" -> "A User with that name already exists."
        "server_url_required" -> "Set the Server URL in Settings first, so the tablet knows where to pair."
        "apk_missing" -> "This Server has no Guard APK to install."
        "dock_offline" -> "The Dock is offline."
        "already_paired" -> "This tablet is already paired with a device."
        "unknown_user" -> "That User no longer exists."
        "not_ready" -> {
            val need = runCatching { AdminJson.parseToJsonElement(e.body).jsonObject["need"]?.jsonPrimitive?.content }.getOrNull()
            if (need != null) needText(TabletNeed.of(need), tablet.accountTypes) else "Could not start the setup."
        }
        else -> "Could not start the setup."
    }
}
