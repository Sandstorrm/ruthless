package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.AdminApp
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminClient

/** The app: its client, session and change stream. Provided once at the root. */
val LocalAdmin = staticCompositionLocalOf<AdminApp> { error("LocalAdmin not provided") }

/** The client of [LocalAdmin]. */
@Composable
fun rememberClient(): AdminClient = LocalAdmin.current.client

// ---- Loading data -----------------------------------------------------------------------------------------------

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Failed(val message: String) : LoadState<Nothing>
    /** [refreshing] is true while a newer copy is being fetched; the old [value] stays on screen. */
    data class Ready<T>(val value: T, val refreshing: Boolean = false) : LoadState<T>
}

class Loader<T>(val state: State<LoadState<T>>, val reload: () -> Unit)

/** A readable message for a failed call. */
fun Throwable.readable(): String = when (this) {
    is AdminApiException -> when (status) {
        401 -> "Signed out"
        404 -> "Not found"
        429 -> "Too many tries; wait a while"
        else -> error?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "The Server answered HTTP $status"
    }
    is IOException -> message?.takeIf { it.isNotBlank() } ?: "Could not reach the Server"
    else -> message ?: "Something went wrong"
}

/**
 * Loads data with [fetch] when first shown, whenever [keys] change, when [Loader.reload] is called, and (with [live])
 * each time the Server says something changed, as the panel's pages do. While a new copy loads, the old one stays.
 */
@Composable
fun <T> rememberLoader(vararg keys: Any?, live: Boolean = true, fetch: suspend AdminClient.() -> T): Loader<T> {
    val app = LocalAdmin.current
    val state = remember { mutableStateOf<LoadState<T>>(LoadState.Loading) }
    var tick by remember { mutableStateOf(0) }
    val latest by androidx.compose.runtime.rememberUpdatedState(fetch)
    LaunchedEffect(*keys, tick) {
        val old = (state.value as? LoadState.Ready<T>)?.value
        if (old != null) state.value = LoadState.Ready(old, refreshing = true)
        state.value = try {
            LoadState.Ready(latest(app.client))
        } catch (e: IOException) {
            if (old != null) LoadState.Ready(old) else LoadState.Failed(e.readable())
        }
    }
    if (live) LaunchedEffect(*keys) { app.events.changes.collect { tick++ } }
    return remember { Loader(state) { tick++ } }
}

/** Shows [loader]'s state: a spinner, an error with Try again, or [content] with the data. */
@Composable
fun <T> LoaderContent(loader: Loader<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    when (val s = loader.state.value) {
        LoadState.Loading -> LoadingState(modifier)
        is LoadState.Failed -> ErrorState(s.message, loader.reload, modifier)
        is LoadState.Ready -> content(s.value)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

@Composable
fun ErrorState(message: String, retry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Could not load", style = MaterialTheme.typography.titleLarge)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
        if (retry != null) OutlinedButton(onClick = retry) { Text("Try again") }
    }
}

/** An empty list's explanation, centered. */
@Composable
fun EmptyState(title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

// ---- Pieces ------------------------------------------------------------------------------------------------------

/** A round avatar with the name's first letter, colored by the name so the same User always looks the same. */
@Composable
fun Avatar(name: String, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val scheme = MaterialTheme.colorScheme
    val tones = listOf(scheme.primaryContainer to scheme.onPrimaryContainer, scheme.secondaryContainer to scheme.onSecondaryContainer, scheme.tertiaryContainer to scheme.onTertiaryContainer)
    val (bg, fg) = tones[(name.hashCode() and 0x7fffffff) % tones.size]
    Surface(modifier.size(size).clip(CircleShape), color = bg, contentColor = fg) {
        Box(contentAlignment = Alignment.Center) { Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
    }
}

/** A confirm dialog like the panel's: [confirmLabel] runs [onConfirm]; set [destructive] for the red button. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            if (destructive) {
                Button(onClick = { onDismiss(); onConfirm() }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(confirmLabel) }
            } else {
                Button(onClick = { onDismiss(); onConfirm() }) { Text(confirmLabel) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The padding every screen's list uses; leave room under the navigation bar. */
val ScreenPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)

/** A scrolling list with the standard padding and gap. */
@Composable
fun ScreenList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** The app-wide snackbar: `LocalSnackbar.current.showSnackbar("Saved")` from a coroutine. */
val LocalSnackbar = staticCompositionLocalOf<androidx.compose.material3.SnackbarHostState> { error("LocalSnackbar not provided") }
