package me.sandstorm.ruthless.admin.user

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExOutlinedButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.Loader
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.connectedButtonShapes
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn

/** How often the numbers are fetched, as the panel does. The Guard reports usage about every 30 seconds while it changes. */
private const val POLL_MS = 5_000L
private const val MAX_MINUTES = 24 * 60
private const val PREFS = "admin_ui"
private const val MINUTES_KEY = "ruthless.grantMinutes"

/** The sentence for a failed call: the Server's own `message` when it sent one. */
internal fun IOException.sentence(fallback: String): String {
    if (this is AdminApiException) {
        val text = try { (AdminJson.parseToJsonElement(body) as? JsonObject)?.get("message") as? JsonPrimitive } catch (_: Exception) { null }
        text?.contentOrNull?.let { return it }
    }
    return readable().ifBlank { fallback }
}

/** Shows a snackbar without holding up the caller (a snackbar suspends until it goes away). */
internal fun CoroutineScope.toast(host: SnackbarHostState, message: String) {
    launch { host.showSnackbar(message) }
}

/** A loader's data for use inside a list item: a small spinner while loading, a line with Try again when it failed. */
@Composable
internal fun <T> InlineLoaded(loader: Loader<T>, content: @Composable (T) -> Unit) {
    when (val s = loader.state.value) {
        LoadState.Loading -> LoadingBox()
        is LoadState.Failed -> Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Could not load: ${s.message}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            ExOutlinedButton(onClick = loader.reload) { Text("Try again") }
        }
        is LoadState.Ready -> content(s.value)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoadingBox() {
    Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

/**
 * What is running for a User now: timed grants (with extend and end), time used today against each daily limit, and
 * a way to grant an app for a while. A grant goes to all of the User's devices, as their limits are shared.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimersCard(userId: String) {
    val timers = rememberLoader(userId) { getAs<UserTimers>("/api/admin/users/$userId/timers") }
    val context = rememberLoader(userId) { getAs<TimerContext>("/api/admin/users/$userId/timer-context") }
    LaunchedEffect(userId) {
        while (true) {
            delay(POLL_MS)
            timers.reload()
        }
    }
    val t = timers.state.value
    val c = context.state.value
    Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        when {
            t is LoadState.Ready && c is LoadState.Ready -> TimersBody(userId, t.value, c.value, onSent = timers.reload)
            t is LoadState.Failed -> ExpressiveCard(Modifier.fillMaxWidth()) { InlineLoaded(timers) {} }
            c is LoadState.Failed -> ExpressiveCard(Modifier.fillMaxWidth()) { InlineLoaded(context) {} }
            else -> ExpressiveCard(Modifier.fillMaxWidth()) { LoadingBox() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimersBody(userId: String, timers: UserTimers, ctx: TimerContext, onSent: () -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val prefs = LocalContext.current.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    var busy by remember { mutableStateOf(false) }
    /** What we just asked for (the end time, 0 for revoked and when), shown at once and dropped when the devices report it or after a while. */
    val pending: SnapshotStateMap<String, Pair<Long, Long>> = remember { mutableStateMapOf() }
    LaunchedEffect(timers, now / 5000) {
        for ((app, p) in pending.toMap()) {
            if (reportedCaughtUp(timers.devices, app, p.first) || System.currentTimeMillis() - p.second >= 20_000) pending.remove(app)
        }
    }

    val labels = ctx.apps.associate { it.id to it.label }
    fun label(id: String) = labels[id] ?: id
    val running = runningGrants(timers.devices, pending.mapValues { it.value.first }, now)
    val rows = usageRows(timers, labels.keys, ctx.limits, ctx.grantsCount, running, now)

    fun send(action: String, app: String, minutes: Int? = null) {
        scope.launch {
            busy = true
            try {
                val body = buildJsonObject {
                    put("action", action)
                    put("app", app)
                    if (minutes != null) put("minutes", minutes)
                }
                val reply = AdminJson.decodeFromJsonElement(GrantReply.serializer(), client.post("/api/admin/users/$userId/grants", body))
                val offline = reply.sent.count { !it.online }
                val message = if (offline > 0) {
                    "Sent to ${reply.sent.size - offline} online, $offline offline (they get it only if they reconnect within 2 minutes)."
                } else {
                    "Sent to ${reply.sent.size} ${if (reply.sent.size == 1) "device" else "devices"}."
                }
                val current = running.firstOrNull { it.app == app }?.endsAt ?: 0L
                pending[app] = pendingEnd(action, current, minutes ?: 0, System.currentTimeMillis()) to System.currentTimeMillis()
                scope.launch { delay(1500); onSent(); delay(2500); onSent() }
                scope.toast(snackbar, message)
            } catch (e: IOException) {
                scope.toast(snackbar, e.sentence("Could not send the command."))
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        // Running grants
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Running grants", style = MaterialTheme.typography.titleMedium)
            if (running.isEmpty()) Muted("No app has extra time right now.")
            running.forEach { g ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label(g.app), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Muted("${span(g.endsAt - now)} left")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { send("extend", g.app, 5) }, enabled = !busy) { Text("+5 min") }
                        OutlinedButton(onClick = { send("extend", g.app, 15) }, enabled = !busy) { Text("+15 min") }
                        FilledTonalButton(
                            onClick = { send("revoke", g.app) }, enabled = !busy,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                        ) { Text("End now") }
                    }
                }
            }
        }

        // Give extra time
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Give extra time", style = MaterialTheme.typography.titleMedium)
            if (!ctx.canGrant) {
                Muted("None of this User's devices report timed grants yet. Update the Guard on them.")
            } else if (ctx.apps.isEmpty()) {
                Muted("No apps yet. They appear after a paired device syncs.")
            } else {
                var app by remember(ctx.apps) { mutableStateOf(ctx.apps.first().id) }
                var expanded by remember { mutableStateOf(false) }
                var minutesText by remember { mutableStateOf(prefs.getString(MINUTES_KEY, null)?.takeIf { it.matches(Regex("\\d{1,4}")) } ?: "15") }
                val minutes = minutesText.toIntOrNull()
                val valid = minutes != null && minutes in 1..MAX_MINUTES
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = label(app), onValueChange = {}, readOnly = true, singleLine = true,
                        label = { Text("App to grant") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        ctx.apps.forEach { a ->
                            DropdownMenuItem(text = { Text(a.label) }, onClick = { app = a.id; expanded = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = {
                            val digits = it.filter(Char::isDigit).take(4)
                            minutesText = digits
                            if (digits.isNotEmpty()) prefs.edit().putString(MINUTES_KEY, digits).apply()
                        },
                        label = { Text("Minutes") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(128.dp),
                    )
                    Button(onClick = { send("start", app, minutes) }, enabled = !busy && valid) { Text("Give") }
                }
            }
            Muted("The app works for that long whatever blocks it, then closes at once. It goes to all of this User's devices.")
        }

        // Used today
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Used today", style = MaterialTheme.typography.titleMedium)
            when {
                timers.devices.isEmpty() -> Muted("No device has reported usage yet.")
                rows.isEmpty() -> Muted("Nothing used yet today.")
                else -> rows.forEach { r -> UsageItem(label(r.app), r) }
            }
            if (timers.devices.isNotEmpty()) {
                val n = timers.devices.size
                Muted("Counted across $n ${if (n == 1) "device" else "devices"}, as the devices last reported.")
            }
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun UsageItem(name: String, r: UsageRow) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (r.out) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                    Text("Out of time", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
        val text = buildString {
            append(span(r.normalMs))
            if (r.grantedMs >= 1000) append(" + ${span(r.grantedMs)} granted")
            if (r.limitMin != null) append(" out of ${r.limitMin} min")
        }
        Muted(text)
        if (r.limitMin != null) Meter(r, "$name used: $text")
    }
}

/**
 * Used time against a limit. The solid part is time used, the next part is time used under a grant, the pale part after it
 * is time still available from a running grant. The track grows past the limit to hold all of it.
 */
@Composable
private fun Meter(r: UsageRow, description: String) {
    val limit = r.limitMin!! * MINUTE_MS
    val used = r.totalMs
    val base = maxOf(limit, used)
    val total = maxOf(base + r.extraMs, 1L).toFloat()
    val scheme = MaterialTheme.colorScheme
    // Segments in order, each with its length; gaps fill the track so the colored parts sit at their true places.
    val normal = r.normalMs.toFloat()
    val granted = r.grantedMs.toFloat()
    val gap = (base - used).toFloat()
    val avail = r.extraMs.toFloat()
    Row(
        Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(scheme.surfaceContainerHighest).semantics { contentDescription = description },
    ) {
        if (normal > 0) Box(Modifier.weight(normal / total).height(8.dp).background(scheme.primary))
        if (granted > 0) Box(Modifier.weight(granted / total).height(8.dp).background(scheme.tertiary))
        if (gap > 0) Box(Modifier.weight(gap / total).height(8.dp))
        if (avail > 0) Box(Modifier.weight(avail / total).height(8.dp).background(scheme.tertiary.copy(alpha = 0.35f)))
    }
}
