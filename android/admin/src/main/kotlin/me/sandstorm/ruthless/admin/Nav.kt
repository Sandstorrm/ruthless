package me.sandstorm.ruthless.admin

import androidx.compose.runtime.mutableStateListOf

/** Where the app is. Home, Policy, Logs and Settings are the top level; a User's page sits on top of Home. */
sealed interface Route {
    data object Home : Route
    data class User(val id: String) : Route
    data object Policy : Route
    /** [userId] filters the logs to one User, as the panel's `/logs?userId=` does. */
    data class Logs(val userId: String? = null) : Route
    data object Settings : Route
}

/** A back stack. Switching tabs starts a new stack; opening a page pushes onto it. */
class AdminNav {
    val stack = mutableStateListOf<Route>(Route.Home)
    val current: Route get() = stack.last()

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
