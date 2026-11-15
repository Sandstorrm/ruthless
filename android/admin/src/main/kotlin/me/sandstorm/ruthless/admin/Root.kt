package me.sandstorm.ruthless.admin

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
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
import me.sandstorm.ruthless.admin.user.UserScreen

private class Tab(val route: Route, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab(Route.Home, "Home", Icons.Filled.Home),
    Tab(Route.Policy, "Policy", Icons.Filled.Security),
    Tab(Route.Logs(), "Logs", Icons.Filled.List),
    Tab(Route.Settings, "Settings", Icons.Filled.Settings),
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
    CompositionLocalProvider(LocalSnackbar provides snackbar) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxWidth >= 600.dp) {
                    Row(Modifier.fillMaxSize()) {
                        Rail(nav)
                        Box(Modifier.weight(1f).fillMaxSize()) { Page(nav) }
                    }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().padding(bottom = 80.dp)) { Page(nav) }
                        Bar(nav, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
                    }
                }
                SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = if (maxWidth >= 600.dp) 0.dp else 88.dp))
            }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun Page(nav: AdminNav) {
    AnimatedContent(targetState = nav.current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { route ->
        when (route) {
            Route.Home -> HomeScreen(nav)
            is Route.User -> UserScreen(route.id, nav)
            Route.Policy -> PolicyScreen(nav)
            is Route.Logs -> LogsScreen(route.userId, nav)
            Route.Settings -> SettingsScreen(nav)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Bar(nav: AdminNav, modifier: Modifier) {
    ShortNavigationBar(modifier) {
        for (t in TABS) {
            ShortNavigationBarItem(selected = nav.tabOf::class == t.route::class, onClick = { nav.tab(t.route) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Rail(nav: AdminNav) {
    WideNavigationRail {
        for (t in TABS) {
            WideNavigationRailItem(railExpanded = false, selected = nav.tabOf::class == t.route::class, onClick = { nav.tab(t.route) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
        }
    }
}
