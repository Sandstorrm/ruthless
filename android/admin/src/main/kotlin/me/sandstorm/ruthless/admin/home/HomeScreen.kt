package me.sandstorm.ruthless.admin.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExTextButton
import me.sandstorm.ruthless.admin.ui.LoadState
import me.sandstorm.ruthless.admin.ui.LoaderContent
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.ScreenPadding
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

/** From this width the User cards sit in two columns, and the page may grow to [WidePageWidth]. */
private val TwoColumnWidth = 840.dp
private val WidePageWidth = 1240.dp

/** Below this width the stat numbers get a smaller size so three tiles still fit in a row. */
private val CompactWidth = 420.dp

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
    val showDockNames = true // The panel's default; it is a browser cookie there, so the app has no setting for it.
    val tablets = tabletsOnHome(docks)

    // One column up to 840 dp, two from there: the hero, the notice and the forms span both, the User cards fill them.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val columns = if (maxWidth >= TwoColumnWidth) 2 else 1
        val compact = maxWidth < CompactWidth
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            modifier = Modifier.widthIn(max = if (columns == 2) WidePageWidth else PageWidth).fillMaxSize(),
            contentPadding = ScreenPadding,
            verticalItemSpacing = 16.dp,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "hero", span = StaggeredGridItemSpan.FullLine) {
                HomeHero(
                    data.users.size, data.users.sumOf { it.devices.size }, data.users.sumOf { u -> u.devices.count { it.online } }, docks, data.serverUrlSet, nav, compact,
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
                UserSection(u, nav, onChanged, if (i < 6) m.springIn(i + 2) else m, index = i)
            }
            if (data.users.isEmpty()) {
                item(key = "empty", span = StaggeredGridItemSpan.FullLine) { NoUsers(Modifier.animateItem().springIn(2)) }
            }
            item(key = "add-user", span = StaggeredGridItemSpan.FullLine) { AddUserForm(onAdded = onChanged, Modifier.animateItem()) }
        }
    }

    SetupDialog(setupTarget, userChoices(data.users), onClose = { setupTarget = null }, onChanged = onChanged)
    if (addingDock) AddDockDialog(known = docks.map { it.id }.toSet(), onDismiss = { addingDock = false }, onPaired = onChanged)
}

/** What a fresh install shows under the stats: a big turning shape and a nudge toward the form below. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NoUsers(modifier: Modifier = Modifier) {
    val turn = rememberTurn(30)
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(112.dp).graphicsLayer { rotationZ = turn }.clip(MaterialShapes.Cookie9Sided.toShape()).background(Tone.Primary.container()))
            Icon(Icons.Filled.Group, contentDescription = null, Modifier.size(48.dp), tint = Tone.Primary.onContainer())
        }
        Text("No Users yet", style = MaterialTheme.typography.headlineMediumEmphasized, textAlign = TextAlign.Center)
        Text("Add the first one below, then pair their tablet.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** The big header: the stats (Users, devices online, Docks) on a tonal card with turning shapes, then the Docks themselves. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeHero(
    users: Int, devices: Int, online: Int, docks: List<DockCard>, serverUrlSet: Boolean, nav: AdminNav, compact: Boolean,
    onAddDock: () -> Unit, modifier: Modifier = Modifier,
) {
    val stat = dockStat(docks)
    val tone = Tone.Secondary
    val turn = rememberTurn(70)
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(40.dp)).background(tone.container())) {
        Blob(MaterialShapes.Cookie9Sided, 200.dp, tone.accent().copy(alpha = 0.14f), Alignment.TopEnd, 60.dp, (-70).dp, turn)
        Blob(MaterialShapes.Flower, 130.dp, tone.accent().copy(alpha = 0.10f), Alignment.BottomStart, (-40).dp, 50.dp, -turn * 1.4f)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeStatTile("$users", null, if (users == 1) "User" else "Users", tone, compact, Modifier.weight(1f).fillMaxHeight())
                HomeStatTile("$online", "/$devices", "devices online", tone, compact, Modifier.weight(1.2f).fillMaxHeight())
                HomeStatTile("${stat.count}", null, stat.label, tone, compact, Modifier.weight(1f).fillMaxHeight(), bad = stat.bad)
            }
            if (docks.isEmpty()) {
                if (serverUrlSet) {
                    ExButton(onClick = onAddDock, Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, contentDescription = null, Modifier.padding(end = 8.dp))
                        Text("Add a Dock")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Set the Server URL to add a Dock.", style = MaterialTheme.typography.bodyLarge, color = tone.onContainer(), modifier = Modifier.weight(1f))
                        ExTextButton(onClick = { nav.tab(Route.Settings) }) { Text("Settings") }
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in docks) DockPill(d)
                }
            }
        }
    }
}

/** One Dock's state as a pill: a light one when it is online, the error color when it is not. */
@Composable
private fun DockPill(d: DockCard) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (d.online) scheme.surfaceContainerLowest.copy(alpha = 0.55f) else scheme.errorContainer
    val fg = if (d.online) Tone.Secondary.onContainer() else scheme.onErrorContainer
    Row(Modifier.clip(CircleShape).background(bg).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (d.online) scheme.primary else scheme.error))
        Text(dockLine(d), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

/** A stat: a big number, a smaller "/total" after it, and what it counts. [bad] turns it into the error color. */
@Composable
private fun HomeStatTile(value: String, small: String?, label: String, tone: Tone, compact: Boolean, modifier: Modifier = Modifier, bad: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (bad) scheme.errorContainer else scheme.surfaceContainerLowest.copy(alpha = 0.55f)
    val fg = if (bad) scheme.onErrorContainer else tone.onContainer()
    Column(modifier.clip(RoundedCornerShape(28.dp)).background(bg).padding(if (compact) 12.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            buildAnnotatedString {
                append(value)
                if (small != null) withStyle(SpanStyle(fontSize = if (compact) 14.sp else 18.sp, fontWeight = FontWeight.Medium)) { append(small) }
            },
            style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = fg, maxLines = 1,
        )
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.85f))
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
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(scheme.tertiaryContainer).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(MaterialShapes.SoftBurst.toShape()).background(scheme.tertiary), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.TabletAndroid, contentDescription = null, tint = scheme.onTertiary)
            }
            Text(
                if (tablets.any { it.tablet.needKind == TabletNeed.New }) "New device detected via Dock" else "Devices found by a Dock",
                style = MaterialTheme.typography.titleLargeEmphasized, color = scheme.onTertiaryContainer, modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((d, t) in tablets) {
                TabletRow(t, dockName = if (showDockNames) d.name else null, dockOnline = d.online, onSetup = onSetup, onRefreshed = onRefreshed)
            }
        }
    }
}
