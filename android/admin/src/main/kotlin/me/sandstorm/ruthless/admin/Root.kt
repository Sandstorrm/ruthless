package me.sandstorm.ruthless.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import me.sandstorm.ruthless.admin.ui.DockHeight
import me.sandstorm.ruthless.admin.ui.DockItem
import me.sandstorm.ruthless.admin.ui.DockMargin
import me.sandstorm.ruthless.admin.ui.FloatingDock
import me.sandstorm.ruthless.admin.ui.LocalDockClearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import me.sandstorm.ruthless.admin.ui.LocalScreenTone
import me.sandstorm.ruthless.admin.ui.Tone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.home.HomeScreen
import me.sandstorm.ruthless.admin.logs.LogsScreen
import me.sandstorm.ruthless.admin.policy.PolicyScreen
import me.sandstorm.ruthless.admin.settings.SettingsScreen
import me.sandstorm.ruthless.admin.ui.LocalAdmin
import me.sandstorm.ruthless.admin.ui.LocalSnackbar
import me.sandstorm.ruthless.admin.ui.swipeAway
import me.sandstorm.ruthless.admin.user.UserScreen
import me.sandstorm.ruthless.admin.ui.LocalOpenDocks
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import me.sandstorm.ruthless.admin.ui.LocalReturns

private class Tab(val route: Route, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TABS = listOf(
    Tab(Route.Home, "Home", Icons.Outlined.Home, Icons.Filled.Home),
    Tab(Route.Policy, "Policy", Icons.Outlined.Shield, Icons.Filled.Shield),
    Tab(Route.Logs(), "Logs", Icons.Outlined.ReceiptLong, Icons.Filled.ReceiptLong),
    Tab(Route.Settings, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/** Sign-in until there is a token, then the app: a navigation bar on a phone, a rail on a tablet. */
@Composable
fun AdminRoot(launchRoute: Route? = null, onLaunchRouteHandled: () -> Unit = {}) {
    val app = LocalAdmin.current
    val session by app.session.state.collectAsState()
    if (!session.signedIn) {
        LoginScreen()
        return
    }
    val nav = remember { AdminNav() }
    val snackbar = remember { SnackbarHostState() }
    BackHandler(enabled = nav.stack.size > 1) { nav.back() }
    // A tapped notification names the page it answers (alerts/AlertIntents).
    androidx.compose.runtime.LaunchedEffect(launchRoute) {
        when (launchRoute) {
            null -> return@LaunchedEffect
            is Route.User -> { nav.tab(Route.Home); nav.open(launchRoute) }
            else -> nav.tab(launchRoute)
        }
        onLaunchRouteHandled()
    }
    // After a link took you somewhere to set something: a bar that brings you back. Its own host, so it does not hold
    // up the other messages, and it goes once you leave by hand.
    val returnBar = remember { SnackbarHostState() }
    LaunchedEffect(nav.back) {
        val point = nav.back ?: return@LaunchedEffect
        val result = returnBar.showSnackbar("From ${point.label}", actionLabel = "Return", withDismissAction = true, duration = SnackbarDuration.Indefinite)
        if (result == SnackbarResult.ActionPerformed) nav.goBack() else nav.back = null
    }
    LaunchedEffect(nav.current) { if (nav.current != Route.Settings) nav.back = null }

    CompositionLocalProvider(LocalSnackbar provides snackbar, LocalOpenDocks provides { from -> nav.docks(from) }, LocalReturns provides nav.returns) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val wide = maxWidth >= 600.dp
                // Pages run to the bottom edge; on a phone the dock floats over them, so they leave this much room at the end.
                val clearance = if (wide) navInset + 24.dp else navInset + DockHeight + DockMargin + 16.dp
                CompositionLocalProvider(LocalDockClearance provides clearance) {
                    if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            Rail(nav)
                            Box(Modifier.weight(1f).fillMaxSize()) { Page(nav) }
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            Page(nav)
                            FloatingDock(
                                TABS.map { t -> DockItem(t.label, t.icon, t.selectedIcon, nav.tabOf::class == t.route::class) { nav.tab(t.route) } },
                                Modifier.align(Alignment.BottomCenter).padding(bottom = navInset + DockMargin),
                            )
                        }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = clearance)) {
                        for (host in listOf(snackbar, returnBar)) SnackbarHost(host) { data ->
                            // Each message starts where it belongs, whatever happened to the one before it.
                            key(data) {
                                Snackbar(
                                    data, modifier = Modifier.swipeAway { data.dismiss() }, shape = RoundedCornerShape(28.dp),
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer, actionColor = MaterialTheme.colorScheme.primary,
                                    dismissActionContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun Page(nav: AdminNav) {
    val tone = when (nav.tabOf) { Route.Policy -> Tone.Tertiary; is Route.Logs -> Tone.Secondary; Route.Settings -> Tone.Primary; else -> Tone.Primary }
    val saved = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalScreenTone provides tone) {
    AnimatedContent(
        targetState = nav.current,
        transitionSpec = {
            val spring = spring<Float>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
            val push = targetState is Route.User && initialState !is Route.User
            val pop = initialState is Route.User && targetState !is Route.User
            when {
                push -> (slideInHorizontally(spring(0.8f, Spring.StiffnessMediumLow)) { it / 3 } + fadeIn(spring)) togetherWith (fadeOut(spring) + scaleOut(spring, 0.94f))
                pop -> (fadeIn(spring) + scaleIn(spring, 0.94f)) togetherWith (slideOutHorizontally(spring(0.8f, Spring.StiffnessMediumLow)) { it / 3 } + fadeOut(spring))
                else -> (fadeIn(spring) + scaleIn(spring, 0.92f)) togetherWith fadeOut(spring)
            }
        },
        label = "page",
    ) { route ->
        saved.SaveableStateProvider(route.toString()) {
        when (route) {
            Route.Home -> HomeScreen(nav)
            is Route.User -> UserScreen(route.id, nav)
            Route.Policy -> PolicyScreen(nav)
            is Route.Logs -> LogsScreen(route.userId, nav)
            Route.Settings -> SettingsScreen(nav)
        }
        }
    }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Rail(nav: AdminNav) {
    WideNavigationRail {
        for (t in TABS) {
            WideNavigationRailItem(railExpanded = false, selected = nav.tabOf::class == t.route::class, onClick = { nav.tab(t.route) }, icon = { Icon(if (nav.tabOf::class == t.route::class) t.selectedIcon else t.icon, null) }, label = { Text(t.label) })
        }
    }
}
