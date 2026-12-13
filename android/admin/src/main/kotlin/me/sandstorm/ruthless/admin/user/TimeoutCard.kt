package me.sandstorm.ruthless.admin.user

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceCard
import me.sandstorm.ruthless.admin.device.TimeoutState
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.rememberClient

private const val MAX_MINUTES = 24 * 60
private const val PREFS = "admin_ui"
private const val MINUTES_KEY = "ruthless.timeoutMinutes"
private const val DEFAULT_MINUTES = "60"

@Serializable private data class TimeoutSent(val online: Boolean = false)
@Serializable private data class TimeoutReply(val devices: List<TimeoutSent> = emptyList(), val unable: Int = 0)

private fun count(n: Int) = "$n ${if (n == 1) "device" else "devices"}"

/** A block's first line: who is locked, and until when. */
private fun lockLine(group: List<DeviceCard>, t: TimeoutState, now: Long): String {
    val who = if (group.size == 1) group.first().name else "${group.size} devices"
    return when {
        t.startsAt > now -> "$who ${if (group.size == 1) "locks" else "lock"} in ${span(t.startsAt - now)}"
        t.endsAt == null -> "$who locked until you end it"
        else -> "$who locked · ${span(t.endsAt - now)} left"
    }
}

/**
 * Locks devices and unlocks them, as the panel's `TimeoutControls` does: what is locked, a block for those locked
 * together, and what starts a lock, laid out like Give extra time: which device (or all), for how many minutes (remembered; none means
 * until ended), and Lock. [url] is the route for all of [devices]; each one has its own.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimeoutCard(url: String, devices: List<DeviceCard>, say: (String) -> Unit, onChanged: () -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val prefs = LocalContext.current.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    var target by remember { mutableStateOf<String?>(null) } // null: all of them
    var picking by remember { mutableStateOf(false) }
    var minutesText by remember { mutableStateOf(prefs.getString(MINUTES_KEY, null)?.takeIf { it.matches(Regex("\\d{1,4}")) } ?: DEFAULT_MINUTES) }
    var busy by remember { mutableStateOf(false) }
    val untimed = minutesText.isEmpty()
    val minutes = minutesText.toIntOrNull()?.takeIf { it in 1..MAX_MINUTES }
    fun setMinutes(text: String) {
        minutesText = text.filter(Char::isDigit).take(4)
        if (minutesText.isNotEmpty()) prefs.edit().putString(MINUTES_KEY, minutesText).apply()
    }

    val running = devices.filter { d -> d.timeout != null && (d.timeout.endsAt == null || d.timeout.endsAt > now) }
    val picked = devices.firstOrNull { it.id == target }
    val chosen = picked?.let(::listOf) ?: devices
    val capable = chosen.count { "timeout" in it.features }
    val unable = chosen.filter { "timeout" !in it.features }
    val why = when {
        devices.isEmpty() -> "There are no devices yet."
        capable == 0 -> "${if (chosen.size == 1) "${chosen[0].name} cannot" else "None of these devices can"} do a timeout yet. Update the Guard app on ${if (chosen.size == 1) "it" else "them"}."
        !untimed && minutes == null -> "Enter 1 to $MAX_MINUTES minutes, or leave it empty."
        else -> null
    }

    /** Sends to each of [to], or with none named to all of them at once, and says once what came of it. */
    fun send(to: List<DeviceCard>?, action: String, more: Int? = null) {
        scope.launch {
            busy = true
            try {
                val body = buildJsonObject {
                    put("action", action)
                    if (more != null) put("minutes", more)
                }
                val urls = to?.map { "/api/admin/devices/${it.id}/timeout" } ?: listOf(url)
                val replies = urls.map { AdminJson.decodeFromJsonElement(TimeoutReply.serializer(), client.post(it, body)) }
                val reply = TimeoutReply(replies.flatMap { it.devices }, replies.sumOf { it.unable })
                val offline = reply.devices.count { !it.online }
                val later = when {
                    offline == 0 -> ""
                    action == "end" -> " $offline offline: still locked until it reconnects, its time runs out or its PIN is entered."
                    else -> " $offline offline: it follows when it reconnects."
                }
                val left = if (reply.unable > 0) " ${count(reply.unable)} cannot: update the Guard." else ""
                val done = when (action) { "start" -> "Timeout sent to"; "extend" -> "Time added on"; else -> "Ended on" }
                say("$done ${count(reply.devices.size)}.$later$left")
                onChanged()
            } catch (e: IOException) {
                say(e.sentence("Could not do that."))
            } finally {
                busy = false
            }
        }
    }
    val start = { send(picked?.let(::listOf), "start", minutes) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Locks that end together (started together, or with no end) share one block and one set of buttons.
        val groups = running.groupBy { d -> d.timeout?.let { if (it.startsAt > now) "soon/${it.startsAt}/${it.endsAt}" else "on/${it.endsAt}" } }.values
        for (group in groups) {
            val t = group.first().timeout ?: continue
            RunningBlock(
                lockLine(group, t, now),
                detail = if (group.size > 1) "${group.joinToString { it.name }}. To end just one, pick it below." else null,
                enabled = !busy,
                onExtend = if (t.endsAt == null) null else ({ m: Int -> send(group, "extend", m) }),
                onEnd = { send(group, "end") },
            )
        }
        ExpressiveCard(Modifier.fillMaxWidth(), tone = Tone.Secondary, contentPadding = PaddingValues(12.dp)) {
            val focus = LocalFocusManager.current
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    PickField("Device to lock", picked?.name ?: "All devices", "Choose another device") { picking = true }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        DropdownMenuItem(text = { Text("All devices") }, onClick = { target = null; picking = false })
                        for (d in devices) DropdownMenuItem(text = { Text(d.name) }, onClick = { target = d.id; picking = false })
                    }
                }
                MinutesStepper(minutesText, ::setMinutes)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    PRESETS.forEachIndexed { i, preset ->
                        ToggleButton(
                            checked = minutes == preset, onCheckedChange = { setMinutes("$preset") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "$preset minutes" },
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                PRESETS.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) { Text("$preset", style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1) }
                    }
                }
                ExButton(onClick = { focus.clearFocus(); start() }, enabled = !busy && why == null, modifier = Modifier.fillMaxWidth()) {
                    Text("Lock", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                if (picked != null && picked in running) {
                    ExTonalButton(onClick = { send(listOf(picked), "end") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("End its lock") }
                }
                why?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 8.dp)) }
            }
        }
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        if (capable > 0 && unable.isNotEmpty()) {
            Text("Will not lock: ${unable.joinToString { it.name }}. Update the Guard app on ${if (unable.size == 1) "it" else "them"}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 8.dp))
        }
        Text(
            (if (untimed) "No time limit: it stays locked until you end it. " else "Clear the minutes to lock until you end it. ") +
            "A locked screen over the whole device. Its PIN also ends it. What stays usable, the warning and the message are set under Timeout in Policy.",
            style = MaterialTheme.typography.bodySmall, color = quiet, modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}
