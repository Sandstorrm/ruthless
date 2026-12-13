package me.sandstorm.ruthless.admin

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.sandstorm.ruthless.admin.ui.Reopen
import me.sandstorm.ruthless.admin.ui.Returns

/** Where the app is. Home, Policy, Logs and Settings are the top level; a User's page sits on top of Home. */
sealed interface Route {
    data object Home : Route
    data class User(val id: String) : Route
    data object Policy : Route
    /** [userId] filters the logs to one User, as the panel's `/logs?userId=` does. */
    data class Logs(val userId: String? = null) : Route
    data object Settings : Route
}

/** The page a jump left, the popup it was in, and what the Return bar calls it. */
data class ReturnPoint(val stack: List<Route>, val label: String, val reopen: Reopen?)

private fun pageName(route: Route) = when (route) {
    Route.Home -> "Home"
    is Route.User -> "the User page"
    Route.Policy -> "Policy"
    is Route.Logs -> "Logs"
    Route.Settings -> "Settings"
}

/** A back stack. Switching tabs starts a new stack; opening a page pushes onto it. */
class AdminNav {
    val stack = mutableStateListOf<Route>(Route.Home)
    val current: Route get() = stack.last()

    /** Set by a "Dock" link; Settings scrolls to its Docks, lights them up and clears it. */
    var showDocks by mutableStateOf(false)

    /** Where Return leads after such a link, while it is offered. */
    var back by mutableStateOf<ReturnPoint?>(null)

    /** The popup Return asks to have open again. */
    val returns = Returns()

    /** Settings, at the Docks, where one is added. [from] is the popup the link was in, if it was in one. */
    fun docks(from: Reopen? = null) {
        back = ReturnPoint(stack.toList(), from?.label ?: pageName(current), from)
        tab(Route.Settings)
        showDocks = true
    }

    /** Back to the page a link took you from, with its popup open again. */
    fun goBack() {
        val point = back ?: return
        back = null
        stack.clear()
        stack.addAll(point.stack)
        returns.wanted = point.reopen
    }

    /** Switches to a top-level tab. */
    fun tab(route: Route) {
        stack.clear()
        stack.add(route)
    }

    fun open(route: Route) {
        stack.add(route)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** The tab the current page belongs to. */
    val tabOf: Route
        get() = when (val r = stack.first()) {
            is Route.Logs -> Route.Logs()
            else -> r
        }
}
