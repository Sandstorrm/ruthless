package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The frame of the device and pairing dialogs: a bottom sheet that opens at its full height, with big top corners and a drag
 * handle. A sheet is its own window and covers the app's snackbar, so pass a [snackbar] state and the frame shows its own
 * host at the bottom (the panel does the same with a toast dock inside the modal). [content] gets `close`, which slides the
 * sheet away and then calls [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogFrame(onDismiss: () -> Unit, snackbar: SnackbarHostState? = null, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    // A sheet is a new window with its own density; keep the app's (they differ only under the debug size overrides).
    val density = LocalDensity.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // For the dialog's own Close and Done: slides it away, as a swipe does, and only then takes it off.
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        CompositionLocalProvider(LocalDensity provides density) {
            // Whatever is pinned to the bottom of the sheet stays above the keyboard.
            Box(Modifier.fillMaxWidth().imePadding()) {
                Column(Modifier.fillMaxWidth()) { content(close) }
                if (snackbar != null) {
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(8.dp)) { data ->
                        key(data) { Snackbar(data, Modifier.swipeAway { data.dismiss() }) }
                    }
                }
            }
        }
    }
}

/** Shows a message on [host], replacing the one on screen. Runs on the composition's scope, so it ends with the dialog. */
@Composable
fun rememberToast(host: SnackbarHostState): (String) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(host, scope) {
        val show: (String) -> Unit = { message ->
            scope.launch {
                host.currentSnackbarData?.dismiss()
                host.showSnackbar(message)
            }
        }
        show
    }
}
