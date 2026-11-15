package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.Route
import me.sandstorm.ruthless.admin.device.Overview
import me.sandstorm.ruthless.admin.net.AdminClient
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.EmptyState
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoaderContent
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenPadding
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader

/** The widest the page grows; wider screens centre it so lines stay readable. */
private val PageWidth = 840.dp

/** Reads everything Home shows: Users with devices, Docks with tablets (`GET /api/admin/overview`) and whether the Server URL is set. */
suspend fun AdminClient.loadHome(): HomeData {
    val overview = getAs<Overview>("/api/admin/overview")
    val docks = AdminJson.decodeFromJsonElement(ListSerializer(DockCard.serializer()), overview.docks)
    val serverUrlSet = try {
        val v = (get("/api/admin/settings/server-url") as? JsonObject)?.get("serverUrl")
        v != null && v !is JsonNull && (v as? JsonPrimitive)?.content?.isNotEmpty() == true
    } catch (e: IOException) {
        false
    }
    return HomeData(overview.users, docks, serverUrlSet)
}

/** Home: every User, their devices, and whether anything needs attention. */
@Composable
fun HomeScreen(nav: AdminNav) {
    val loader = rememberLoader { loadHome() }
    // The pull-to-refresh spinner shows for a pull only, not for the live reloads the Server's changes trigger.
    var pulled by remember { mutableStateOf(false) }
    val refreshing = (loader.state.value as? LoadState.Ready)?.refreshing == true
    LaunchedEffect(refreshing) { if (!refreshing) pulled = false }
    Screen(title = "Home") {
        PullToRefreshBox(isRefreshing = pulled, onRefresh = { pulled = true; loader.reload() }, modifier = Modifier.fillMaxSize()) {
            LoaderContent(loader) { data -> HomeContent(data, nav, onChanged = loader.reload) }
        }
    }
}

@Composable
private fun HomeContent(data: HomeData, nav: AdminNav, onChanged: () -> Unit) {
    val client = rememberClient()
    // The Dock reports on its own every few seconds and that is not a change the Server announces, so read the Docks
    // again every 4 seconds while the app is on screen (the panel does the same).
    var docks by remember(data) { mutableStateOf(data.docks) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(data) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(4000)
                try {
                    docks = AdminJson.decodeFromJsonElement(DocksPayload.serializer(), client.get("/api/admin/docks")).docks
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    // Keep what is on screen.
                }
            }
        }
    }

    var setupTarget by remember { mutableStateOf<TabletCard?>(null) }
    var addingDock by remember { mutableStateOf(false) }
    val showDockNames = true // The panel's default; it is a browser cookie there, so the app has no setting for it.
    val tablets = tabletsOnHome(docks)

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "hero") {
            HomeHero(data.users.size, data.users.sumOf { it.devices.size }, data.users.sumOf { u -> u.devices.count { it.online } }, docks, data.serverUrlSet, nav, onAddDock = { addingDock = true }, Modifier.widthIn(max = PageWidth))
        }
        if (tablets.isNotEmpty()) {
            item(key = "tablets") {
                TabletsNotice(tablets, showDockNames, onSetup = { setupTarget = it }, onRefreshed = onChanged, Modifier.widthIn(max = PageWidth))
            }
        }
        items(data.users, key = { it.id }) { u ->
            UserSection(u, nav, onChanged, Modifier.widthIn(max = PageWidth))
        }
        if (data.users.isEmpty()) {
            item(key = "empty") {
                EmptyState("No Users yet", "Add the first one below, then pair their tablet.", Modifier.widthIn(max = PageWidth))
            }
        }
        item(key = "add-user") { AddUserForm(onAdded = onChanged, Modifier.widthIn(max = PageWidth)) }
    }

    SetupDialog(setupTarget, userChoices(data.users), onClose = { setupTarget = null }, onChanged = onChanged)
    if (addingDock) AddDockDialog(known = docks.map { it.id }.toSet(), onDismiss = { addingDock = false }, onPaired = onChanged)
}

/** The big header: what the page is for, then the stats (Users, devices online, Docks). */
@Composable
private fun HomeHero(users: Int, devices: Int, online: Int, docks: List<DockCard>, serverUrlSet: Boolean, nav: AdminNav, onAddDock: () -> Unit, modifier: Modifier = Modifier) {
    val stat = dockStat(docks)
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Every User, their devices, and whether anything needs your attention.", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(Modifier.weight(1f).fillMaxHeight(), label = if (users == 1) "User" else "Users") { Big("$users") }
                StatTile(Modifier.weight(1f).fillMaxHeight(), label = "devices online") { Big("$online", "/$devices") }
                StatTile(Modifier.weight(1f).fillMaxHeight(), label = stat.label, bad = stat.bad) { Big("${stat.count}") }
            }
            if (docks.isEmpty()) {
                if (serverUrlSet) {
                    Button(onClick = onAddDock) {
                        Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp))
                        Text("Add a Dock")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Set the Server URL to add a Dock.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
                        TextButton(onClick = { nav.tab(Route.Settings) }) { Text("Settings") }
                    }
                }
            } else {
                Column {
                    for (d in docks) {
                        Text(dockLine(d), style = MaterialTheme.typography.bodySmall, color = if (d.online) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(modifier: Modifier, label: String, bad: Boolean = false, value: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.large, color = if (bad) scheme.errorContainer else scheme.surfaceContainerLowest, contentColor = if (bad) scheme.onErrorContainer else scheme.onSurface) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            value()
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (bad) scheme.onErrorContainer else scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Big(main: String, small: String? = null) {
    Text(
        buildAnnotatedString {
            append(main)
            if (small != null) withStyle(SpanStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal)) { append(small) }
        },
        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
    )
}

/**
 * Every tablet a Dock can see that is not yet a device of a User. A tablet never just disappears from Home: it is here
 * until it is paired, and after that it is on its User's card.
 */
@Composable
private fun TabletsNotice(tablets: List<TabletOnHome>, showDockNames: Boolean, onSetup: (TabletCard) -> Unit, onRefreshed: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.TabletAndroid, contentDescription = null)
                Text(
                    if (tablets.any { it.tablet.needKind == TabletNeed.New }) "New device detected via Dock" else "Devices found by a Dock",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() },
                )
            }
            for ((d, t) in tablets) {
                TabletRow(t, dockName = if (showDockNames) d.name else null, dockOnline = d.online, onSetup = onSetup, onRefreshed = onRefreshed)
            }
        }
    }
}
