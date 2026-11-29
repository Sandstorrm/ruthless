package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/**
 * The frame of the device and pairing dialogs: a wide container with big corners (44 dp) in its own window, full width on a
 * phone and at most 560 dp on a tablet. It springs open (a little overshoot) when it appears. A window covers the app's
 * snackbar, so pass a [snackbar] state and the frame shows its own host at the bottom (the panel does the same with a toast
 * dock inside the modal).
 */
@Composable
fun DialogFrame(onDismiss: () -> Unit, snackbar: SnackbarHostState? = null, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val open = remember { Animatable(0f) }
        LaunchedEffect(Unit) { open.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
            Surface(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().graphicsLayer {
                    val v = open.value
                    scaleX = 0.88f + 0.12f * v
                    scaleY = 0.88f + 0.12f * v
                    alpha = v.coerceIn(0f, 1f)
                },
                shape = RoundedCornerShape(44.dp), color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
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
