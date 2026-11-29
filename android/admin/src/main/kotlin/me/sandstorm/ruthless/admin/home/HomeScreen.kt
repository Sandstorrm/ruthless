package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTonalButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoaderContent
import me.sandstorm.ruthless.admin.ui.LocalDockClearance
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.Tone
import me.sandstorm.ruthless.admin.ui.accent
import me.sandstorm.ruthless.admin.ui.container
import me.sandstorm.ruthless.admin.ui.onContainer
import me.sandstorm.ruthless.admin.ui.rememberClient
import me.sandstorm.ruthless.admin.ui.rememberLoader
import me.sandstorm.ruthless.admin.ui.rememberTurn
import me.sandstorm.ruthless.admin.ui.springIn

/** The widest the page grows with one column; wider screens centre it so lines stay readable. */
private val PageWidth = 840.dp

/** From this width the User cards sit in two columns and the stats in one row, and the page may grow to [WidePageWidth]. */
private val TwoColumnWidth = 840.dp
private val WidePageWidth = 1240.dp

/** The floating "Add a User" button (80 dp) and the gaps around it: the list ends this far above the dock's clearance. */
private val FabRoom = 96.dp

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
    Screen(title = "Home", subtitle = "Every User and their devices") {
        PullToRefreshBox(isRefreshing = pulled, onRefresh = { pulled = true; loader.reload() }, modifier = Modifier.fillMaxSize()) {
            LoaderContent(loader) { data -> HomeContent(data, nav, onChanged = loader.reload) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    var addingUser by remember { mutableStateOf(false) }
    val showDockNames = true // The panel's default; it is a browser cookie there, so the app has no setting for it.
    val tablets = tabletsOnHome(docks)
    val grid = rememberLazyStaggeredGridState()
    // The floating button shows its words at the top of the page and shrinks to its icon once the list is scrolled.
    val fabExpanded by remember { derivedStateOf { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset < 24 } }

    // One column up to 840 dp, two from there: the stats, the notice and the empty state span both, the User cards fill them.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= TwoColumnWidth
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(if (wide) 2 else 1),
            state = grid,
            modifier = Modifier.widthIn(max = if (wide) WidePageWidth else PageWidth).fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = LocalDockClearance.current + FabRoom),
            verticalItemSpacing = 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "stats", span = StaggeredGridItemSpan.FullLine) {
                HomeStats(
                    data.users.size, data.users.sumOf { it.devices.size }, data.users.sumOf { u -> u.devices.count { it.online } }, docks, data.serverUrlSet, nav, wide,
                    onAddDock = { addingDock = true }, modifier = Modifier.animateItem().springIn(0),
                )
            }
            if (tablets.isNotEmpty()) {
                item(key = "tablets", span = StaggeredGridItemSpan.FullLine) {
                    TabletsNotice(tablets, showDockNames, onSetup = { setupTarget = it }, onRefreshed = onChanged, Modifier.animateItem().springIn(1))
                }
            }
            itemsIndexed(data.users, key = { _, u -> u.id }) { i, u ->
                // Only the first few cards stagger in; later ones just appear as the list scrolls to them.
                val m = Modifier.animateItem()
                UserSection(u, nav, onChanged, if (i < 3) m.springIn(i + 2) else m, index = i)
            }
            if (data.users.isEmpty()) {
                item(key = "empty", span = StaggeredGridItemSpan.FullLine) { NoUsers(Modifier.animateItem().springIn(2)) }
            }
        }
        MediumExtendedFloatingActionButton(
            onClick = { addingUser = true },
            expanded = fabExpanded,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            icon = { Icon(Icons.Filled.PersonAdd, contentDescription = "Add a User", Modifier.size(28.dp)) },
            text = { Text("Add a User") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = LocalDockClearance.current),
        )
    }

    if (addingUser) AddUserSheet(onDismiss = { addingUser = false }, onAdded = onChanged)
    SetupDialog(setupTarget, userChoices(data.users), onClose = { setupTarget = null }, onChanged = onChanged)
    if (addingDock) AddDockDialog(known = docks.map { it.id }.toSet(), onDismiss = { addingDock = false }, onPaired = onChanged)
}

/** What a fresh install shows under the stats: a big turning shape and a nudge toward the floating button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NoUsers(modifier: Modifier = Modifier) {
    val turn = rememberTurn(30)
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(144.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(144.dp).graphicsLayer { rotationZ = turn }.clip(MaterialShapes.Cookie9Sided.toShape()).background(Tone.Primary.container()))
            Icon(Icons.Filled.Group, contentDescription = null, Modifier.size(64.dp), tint = Tone.Primary.onContainer())
        }
        Text("No Users yet", style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Add the first one below, then pair their tablet.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * The stats as color blocks (devices online large, Users and the Dock beside it; three in a row when [wide]), then the
 * Docks themselves. An offline Dock is not drawn as an error, as on the panel.
 */
@Composable
private fun HomeStats(
    users: Int, devices: Int, online: Int, docks: List<DockCard>, serverUrlSet: Boolean, nav: AdminNav, wide: Boolean,
    onAddDock: () -> Unit, modifier: Modifier = Modifier,
) {
    val stat = dockStat(docks)
    val usersLabel = if (users == 1) "User" else "Users"
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigStat("$online", "/$devices", "devices online", Modifier.weight(if (wide) 1.3f else 1f).fillMaxHeight())
            if (wide) {
                SideStat("$users", usersLabel, Tone.Secondary, RoundedCornerShape(36.dp), Modifier.weight(1f).fillMaxHeight())
                SideStat("${stat.count}", stat.label, Tone.Primary, RoundedCornerShape(36.dp), Modifier.weight(1f).fillMaxHeight())
            } else {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideStat("$users", usersLabel, Tone.Secondary, RoundedCornerShape(36.dp, 36.dp, 12.dp, 12.dp), Modifier.weight(1f).fillMaxWidth())
                    SideStat("${stat.count}", stat.label, Tone.Primary, RoundedCornerShape(12.dp, 12.dp, 36.dp, 36.dp), Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        if (docks.isEmpty()) {
            if (serverUrlSet) {
                ExTonalButton(onClick = onAddDock, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp))
                    Text("Add a Dock")
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Set the Server URL to add a Dock.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    ExButton(onClick = { nav.tab(Route.Settings) }) { Text("Settings") }
                }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (d in docks) DockPill(d)
            }
        }
    }
}

/** The headline number: devices online out of all of them, huge, with a shape cut into the corner. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BigStat(value: String, total: String, label: String, modifier: Modifier = Modifier) {
    val tone = Tone.Tertiary
    val ink = tone.onContainer()
    Box(modifier.heightIn(min = 168.dp).clip(RoundedCornerShape(44.dp, 16.dp, 44.dp, 44.dp)).background(tone.container())) {
        Blob(MaterialShapes.Sunny, 132.dp, tone.accent().copy(alpha = 0.18f), Alignment.TopEnd, 44.dp, (-44).dp, 0f)
        Column(Modifier.matchParentSize().padding(20.dp), verticalArrangement = Arrangement.Bottom) {
            Row {
                Text(value, style = MaterialTheme.typography.displayLargeEmphasized.copy(fontSize = 76.sp, lineHeight = 80.sp, fontWeight = FontWeight.Bold), color = ink, maxLines = 1, modifier = Modifier.alignByBaseline())
                Text(total, style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.Bold, color = ink.copy(alpha = 0.7f), maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            Text(label, style = MaterialTheme.typography.titleMediumEmphasized, fontWeight = FontWeight.Bold, color = ink)
        }
    }
}

/** A smaller stat block: the number and what it counts, side by side. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SideStat(value: String, label: String, tone: Tone, shape: RoundedCornerShape, modifier: Modifier = Modifier) {
    val ink = tone.onContainer()
    Row(
        modifier.heightIn(min = 80.dp).clip(shape).background(tone.container()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(value, style = MaterialTheme.typography.displayMediumEmphasized, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink, modifier = Modifier.weight(1f))
    }
}

/** One Dock's state as a quiet pill; the dot is lit when it is online. */
@Composable
private fun DockPill(d: DockCard) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(scheme.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (d.online) scheme.primary else scheme.outline))
        Text(dockLine(d), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (d.online) scheme.onSurface else scheme.onSurfaceVariant)
    }
}

/**
 * Every tablet a Dock can see that is not yet a device of a User. A tablet never just disappears from Home: it is here
 * until it is paired, and after that it is on its User's card.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabletsNotice(tablets: List<TabletOnHome>, showDockNames: Boolean, onSetup: (TabletCard) -> Unit, onRefreshed: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(40.dp)).background(scheme.tertiaryContainer).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(64.dp).clip(MaterialShapes.SoftBurst.toShape()).background(scheme.onTertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.TabletAndroid, contentDescription = null, Modifier.size(32.dp), tint = scheme.tertiaryContainer)
            }
            Text(
                if (tablets.any { it.tablet.needKind == TabletNeed.New }) "New device detected via Dock" else "Devices found by a Dock",
                style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer, modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((d, t) in tablets) {
                TabletRow(t, dockName = if (showDockNames) d.name else null, dockOnline = d.online, onSetup = onSetup, onRefreshed = onRefreshed)
            }
        }
    }
}
