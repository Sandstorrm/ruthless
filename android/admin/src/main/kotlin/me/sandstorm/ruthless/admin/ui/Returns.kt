package me.sandstorm.ruthless.admin.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** A popup to have open again on the way back: [key] names who owns it, [data] is where you were inside it. */
data class Reopen(val key: String, val label: String, val data: Map<String, String> = emptyMap())

/** The popup Return asks for, until its owner takes it. The panel's `useReopen`. */
class Returns {
    var wanted by mutableStateOf<Reopen?>(null)
}

val LocalReturns = staticCompositionLocalOf { Returns() }

/** Provided around a popup's content: a jump made from inside it comes back to it. */
val LocalReturnHere = compositionLocalOf<Reopen?> { null }

/** For whoever owns a popup: [open] runs when Return asks for it, with where you were inside. */
@Composable
fun OnReopen(key: String, open: (Map<String, String>) -> Unit) {
    val returns = LocalReturns.current
    val latest by rememberUpdatedState(open)
    LaunchedEffect(returns.wanted) {
        val wanted = returns.wanted
        if (wanted?.key == key) {
            returns.wanted = null
            latest(wanted.data)
        }
    }
}
