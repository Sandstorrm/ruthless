package me.sandstorm.ruthless.admin.user

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import me.sandstorm.ruthless.admin.ui.ColorCard
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.GroupGap
import me.sandstorm.ruthless.admin.ui.GroupItem
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.Loader
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.ShapeBadge
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.connectedButtonShapes
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.springIn
import me.sandstorm.ruthless.admin.ui.toneAt

/** How often the numbers are fetched, as the panel does. The Guard reports usage about every 30 seconds while it changes. */
private const val POLL_MS = 5_000L
private const val MAX_MINUTES = 24 * 60
private const val PREFS = "admin_ui"
private const val MINUTES_KEY = "ruthless.grantMinutes"

/** The lengths offered as one tap; any other can be typed or stepped to. */
private val PRESETS = listOf(5, 15, 30, 60)
private const val STEP = 5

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
        is LoadState.Failed -> ColorCard(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Could not load: ${s.message}", style = MaterialTheme.typography.bodyLarge)
                ExTonalButton(onClick = loader.reload) { Text("Try again") }
            }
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
            t is LoadState.Failed -> InlineLoaded(timers) {}
            c is LoadState.Failed -> InlineLoaded(context) {}
            else -> ExpressiveCard(Modifier.fillMaxWidth()) { LoadingBox() }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TimersBody(userId: String, timers: UserTimers, ctx: TimerContext, onSent: () -> Unit) {
    val client = rememberClient()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current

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

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Running grants: a solid card per app with a huge countdown, and +5 / +15 / End now as a connected group.
        if (running.isEmpty()) {
            ExpressiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeBadge("no-grant", Tone.Secondary, size = 56.dp) { Icon(Icons.Filled.HourglassTop, null, tint = Tone.Secondary.onContainer()) }
                    Text("No app has extra time right now.", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
            }
        }
        running.forEachIndexed { i, g ->
            key(g.app) { GrantCard(label(g.app), span(g.endsAt - now), !busy, Modifier.springIn(i), onExtend = { send("extend", g.app, it) }, onEnd = { send("revoke", g.app) }) }
        }

        SubTitle("Give extra time")
        GiveForm(ctx, ::label, !busy) { app, minutes -> send("start", app, minutes) }

        SubTitle("Used today")
        when {
            timers.devices.isEmpty() -> ExpressiveCard(Modifier.fillMaxWidth()) { Text("No device has reported usage yet.", style = MaterialTheme.typography.bodyLarge) }
            rows.isEmpty() -> ExpressiveCard(Modifier.fillMaxWidth()) { Text("Nothing used yet today.", style = MaterialTheme.typography.bodyLarge) }
            else -> Column(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                rows.forEachIndexed { i, r ->
                    key(r.app) { GroupItem(i, rows.size, Modifier.springIn(i)) { UsageItem(label(r.app), r) } }
                }
            }
        }
        if (timers.devices.isNotEmpty()) {
            val n = timers.devices.size
            Note("Counted across $n ${if (n == 1) "device" else "devices"}, as the devices last reported.")
        }
    }
}

/** A heading inside the Timers section, one step quieter than the page's section titles. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 12.dp))
}

/** A footnote under a card. */
@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GrantCard(name: String, left: String, enabled: Boolean, modifier: Modifier, onExtend: (Int) -> Unit, onEnd: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ColorCard(scheme.primary, scheme.onPrimary, modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Text(name, style = MaterialTheme.typography.titleLargeEmphasized)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(left, style = MaterialTheme.typography.displayMediumEmphasized, modifier = Modifier.alignByBaseline())
                    Text("left", style = MaterialTheme.typography.titleLarge, modifier = Modifier.alignByBaseline())
                }
            }
            val quiet = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
            val danger = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                listOf(Triple("+5 min", quiet) { onExtend(5) }, Triple("+15 min", quiet) { onExtend(15) }, Triple("End now", danger, onEnd)).forEachIndexed { i, (text, colors, action) ->
                    FilledTonalButton(
                        onClick = action, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                        shapes = connectedButtonShapes(i, 3), contentPadding = PaddingValues(horizontal = 8.dp), colors = colors,
                    ) { Text(text, style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1) }
                }
            }
        }
    }
}

/**
 * Give extra time: the app is picked in a bottom sheet, the length with presets, steps or typing, and one big button sends
 * it. The last length is remembered, as the panel does.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GiveForm(ctx: TimerContext, label: (String) -> String, enabled: Boolean, give: (app: String, minutes: Int) -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    ExpressiveCard(Modifier.fillMaxWidth(), tone = Tone.Secondary, contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!ctx.canGrant || ctx.apps.isEmpty()) {
                Text(
                    if (!ctx.canGrant) "None of this User's devices report timed grants yet. Update the Guard on them." else "No apps yet. They appear after a paired device syncs.",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp),
                )
                return@Column
            }
            var app by remember(ctx.apps) { mutableStateOf(ctx.apps.first().id) }
            var picking by remember { mutableStateOf(false) }
            var minutesText by remember { mutableStateOf(prefs.getString(MINUTES_KEY, null)?.takeIf { it.matches(Regex("\\d{1,4}")) } ?: "15") }
            val minutes = minutesText.toIntOrNull()
            val valid = minutes != null && minutes in 1..MAX_MINUTES

            fun setMinutes(text: String) {
                val digits = text.filter(Char::isDigit).take(4)
                minutesText = digits
                if (digits.isNotEmpty()) prefs.edit().putString(MINUTES_KEY, digits).apply()
            }

            AppField(label(app)) { picking = true }
            val focus = LocalFocusManager.current
            val lengthAndGive = remember { BringIntoViewRequester() }
            var typing by remember { mutableStateOf(false) }
            LaunchedEffect(typing) {
                if (typing) {
                    delay(350) // after the keyboard has taken its room
                    lengthAndGive.bringIntoView()
                }
            }
            Column(Modifier.bringIntoViewRequester(lengthAndGive).onFocusChanged { typing = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                ExButton(onClick = { focus.clearFocus(); if (minutes != null) give(app, minutes) }, enabled = enabled && valid, modifier = Modifier.fillMaxWidth()) {
                    Text(if (valid) "Give ${span(minutes!! * MINUTE_MS)}" else "Give", style = MaterialTheme.typography.titleMediumEmphasized)
                }
            }
            Text(
                "The app works for that long whatever blocks it, then closes at once. It goes to all of this User's devices.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 8.dp),
            )
            if (picking) AppSheet(ctx.apps, app, onPick = { app = it; picking = false }, onDismiss = { picking = false })
        }
    }
}

/** The app to grant, as a tall filled field that opens the picker sheet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppField(name: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ColorCard(scheme.surface, scheme.onSurface, Modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LetterBadge(name)
            Column(Modifier.weight(1f)) {
                Text("App to grant", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text(name, style = MaterialTheme.typography.titleLargeEmphasized)
            }
            Icon(Icons.Filled.UnfoldMore, contentDescription = "Choose another app", tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LetterBadge(name: String, tone: Tone = toneAt(name.hashCode() and 0x7fffffff)) {
    ShapeBadge(name, tone, size = 48.dp) {
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = tone.onContainer())
    }
}

/** A big editable number of minutes between a minus and a plus button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MinutesStepper(text: String, onChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val value = text.toIntOrNull() ?: 0
    val style = MaterialTheme.typography.displaySmallEmphasized.copy(color = scheme.onSurface, textAlign = TextAlign.Center)
    val measured = rememberTextMeasurer().measure(text.ifEmpty { "0" }, style, maxLines = 1).size.width
    val digits = with(LocalDensity.current) { measured.toDp() } + 4.dp // room for the cursor
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Steps land on multiples of five: 12 goes down to 10 and up to 15.
        StepButton(Icons.Filled.Remove, "Less time", value > 1) { onChange("${(((value - 1) / STEP) * STEP).coerceIn(1, MAX_MINUTES)}") }
        Surface(Modifier.weight(1f).heightIn(min = 72.dp), shape = CircleShape, color = scheme.surface) {
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Row {
                BasicTextField(
                    value = text, onValueChange = onChange, singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier.width(digits).alignByBaseline().semantics { contentDescription = "Minutes" },
                )
                Text("min", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp).alignByBaseline())
                }
            }
        }
        StepButton(Icons.Filled.Add, "More time", value < MAX_MINUTES) { onChange("${((value / STEP + 1) * STEP).coerceIn(1, MAX_MINUTES)}") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(56.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(28.dp))
    }
}

/** The apps of the User's devices to pick one from, with a search field when there are many. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppSheet(apps: List<GrantApp>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("App to grant", style = MaterialTheme.typography.headlineMediumEmphasized, modifier = Modifier.padding(horizontal = 8.dp))
            if (apps.size > 8) {
                TextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search apps") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                    shape = CircleShape, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = scheme.surfaceContainerHighest, unfocusedContainerColor = scheme.surfaceContainerHighest,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
            if (shown.isEmpty()) Text("No app has that name.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(GroupGap), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(shown, key = { _, a -> a.id }) { i, a ->
                    val on = a.id == selected
                    GroupItem(
                        i, shown.size, Modifier.animateItem(), onClick = { onPick(a.id) },
                        color = if (on) scheme.primaryContainer else scheme.surfaceContainerHighest,
                        contentColor = if (on) scheme.onPrimaryContainer else scheme.onSurface,
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (on) LetterBadge(a.label, Tone.Neutral) else LetterBadge(a.label)
                            Text(a.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (on) Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.padding(end = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** One app's line in Used today: name and time used large, and against a limit a wavy bar. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsageItem(name: String, r: UsageRow) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMediumEmphasized)
                val detail = listOfNotNull(
                    r.limitMin?.let { "out of $it min" },
                    if (r.grantedMs >= 1000) "+ ${span(r.grantedMs)} granted" else null,
                ).joinToString(" · ")
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            if (r.out) {
                Surface(shape = CircleShape, color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
                    Text("Out of time", style = MaterialTheme.typography.labelMediumEmphasized, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
            Text(span(r.normalMs), style = MaterialTheme.typography.titleLargeEmphasized, color = if (r.out) scheme.error else scheme.primary)
        }
        if (r.limitMin != null) {
            val text = buildString {
                append(span(r.normalMs))
                if (r.grantedMs >= 1000) append(" + ${span(r.grantedMs)} granted")
                append(" out of ${r.limitMin} min")
            }
            Meter(r, "$name used: $text")
        }
    }
}

/**
 * Used time against a limit as a wavy bar. It is primary while there is room, tertiary from 80 % of the limit and error at or
 * over it. A grant still running gives the bar more room: the track grows by what the grant has left.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Meter(r: UsageRow, description: String) {
    val limit = r.limitMin!! * MINUTE_MS
    val used = r.totalMs
    val total = maxOf(maxOf(limit, used) + r.extraMs, 1L).toFloat()
    val scheme = MaterialTheme.colorScheme
    val ratio = if (limit > 0) used.toFloat() / limit else 1f
    val target = when {
        r.out -> scheme.error
        ratio >= 0.8f -> scheme.tertiary
        else -> scheme.primary
    }
    val color by animateColorAsState(target, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "meter")
    val progress by animateFloatAsState((used.toFloat() / total).coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultEffectsSpec(), label = "meterProgress")
    LinearWavyProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        color = color, trackColor = scheme.secondaryContainer,
    )
}
