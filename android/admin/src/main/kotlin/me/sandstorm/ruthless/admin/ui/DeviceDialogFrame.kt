package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/**
 * The frame of the device and pairing dialogs: a wide rounded card in its own window, full width on a phone and at most
 * 560 dp on a tablet. A window covers the app's snackbar, so pass a [snackbar] state and the frame shows its own host at
 * the bottom (the panel does the same with a toast dock inside the modal).
 */
@Composable
fun DialogFrame(onDismiss: () -> Unit, snackbar: SnackbarHostState? = null, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box {
                    Column(content = content)
                    if (snackbar != null) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(8.dp))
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
