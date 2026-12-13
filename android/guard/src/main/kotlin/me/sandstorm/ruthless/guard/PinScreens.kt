package me.sandstorm.ruthless.guard

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import me.sandstorm.ruthless.core.VersionName
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.BiasAlignment
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon

/** The Guard's Material 3 Expressive theme: the expressive color roles, shapes and spring motion. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GuardTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else expressiveLightColorScheme(),
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/**
 * Surface with slowly turning Material shapes behind [content]. [page] (0 lock page, 1 home page) is read while drawing,
 * not while composing, so a swipe moves the shapes a little without recomposing anything.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveBackground(page: () -> Float = { 0f }, content: @Composable BoxScope.() -> Unit) {
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(
        0f, 360f, infiniteRepeatable(tween(90_000, easing = LinearEasing), RepeatMode.Restart), label = "turn",
    )
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(c.surface)) {
        Blob(MaterialShapes.Cookie12Sided, 620.dp, Alignment.TopStart, (-220).dp, (-200).dp, (-160).dp, page, c.primaryContainer, turn)
        Blob(MaterialShapes.Sunny, 420.dp, Alignment.BottomEnd, 120.dp, 140.dp, (-200).dp, page, c.tertiaryContainer, -turn * 0.7f)
        Blob(MaterialShapes.Flower, 260.dp, Alignment.TopEnd, 60.dp, (-40).dp, (-120).dp, page, c.secondaryContainer, turn * 1.4f)
        Blob(MaterialShapes.Clover4Leaf, 200.dp, Alignment.BottomStart, (-50).dp, 60.dp, (-90).dp, page, c.secondaryContainer.copy(alpha = 0.7f), -turn)
        // This is not a Surface, which would set the colour of text on it: without this, text that names no colour came out
        // black, unreadable in the dark theme.
        CompositionLocalProvider(LocalContentColor provides c.onSurface) { content() }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.Blob(
    shape: RoundedPolygon, size: Dp, align: Alignment, x: Dp, y: Dp, slide: Dp, page: () -> Float, color: Color, rotation: Float,
) {
    Box(
        Modifier.align(align).offset { IntOffset((x + slide * page()).roundToPx(), y.roundToPx()) }.size(size)
            .graphicsLayer { rotationZ = rotation }
            .clip(shape.toShape())
            .background(color),
    )
}

/** Shown when the tablet has no PIN to check: the name at the top of the page, the version at the bottom. [onScan] is set while the Guard is not paired. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoPinScreen(onScan: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp)) {
            Title(Modifier.align(Alignment.Center))
            if (onScan != null) {
                Button(onClick = onScan, Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) { Text("Scan pairing code") }
            }
            Text(
                "Guard v${VersionName.of(BuildConfig.REPO_VERSION, BuildConfig.RELEASES)}",
                Modifier.align(Alignment.BottomCenter),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Title(modifier: Modifier = Modifier, size: TextUnit = 88.sp) {
    Text(
        "Ruthless", modifier,
        style = MaterialTheme.typography.displayLargeEmphasized.copy(fontSize = size, fontWeight = FontWeight.Black),
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        textAlign = TextAlign.Center,
    )
}

/** Where the keypad sits on a screen wide enough to move it, like the One UI lock screen. */
enum class PadPosition(val bias: Float) { Left(-1f), Center(0f), Right(1f) }

/** What the keypad shows. The activity owns the state; this only draws it. */
data class KeypadState(val length: Int, val digits: List<Char>, val message: String, val lockedMs: Long, val checking: Boolean, val position: PadPosition)

private val Gap = 8.dp

/** Height the title takes at the top of the keypad and home pages. */
private val TitleArea = 100.dp

/**
 * Keys scale with the screen's short side, so the pad does not change when the tablet turns, and stay inside a dp range
 * (a dp is the same physical size on every device) so a big screen does not blow them up. The title is not part of the
 * pad: it stays at the top while the pad moves.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeypadScreen(
    state: KeypadState,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onSubmit: () -> Unit,
    onMove: (PadPosition) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val movable = maxWidth >= 600.dp // Wide enough to shift the pad aside.
        val short = minOf(maxWidth, maxHeight)
        // Room under the title and above the version line, minus the dots, message and arrow row.
        val room = maxHeight - TitleArea - 48.dp - 110.dp - if (movable) 56.dp else 0.dp
        val keyH = minOf(short * 0.075f, (room - Gap * 3) / 4).coerceIn(40.dp, 60.dp)
        val keyW = (keyH * 1.35f).coerceAtMost((maxWidth - 48.dp - Gap * 2) / 3)
        val padW = keyW * 3 + Gap * 2
        val bias by animateFloatAsState(if (movable) state.position.bias else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "pad")
        Title(Modifier.align(Alignment.TopCenter).padding(top = 28.dp), size = 52.sp)
        Column(
            Modifier.align(BiasAlignment(bias, 0.15f)).padding(horizontal = if (movable) 64.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Enter PIN", style = MaterialTheme.typography.titleLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            PinDots(state.length, padW)
            Text(
                if (state.lockedMs > 0) "Too many wrong tries. Try again in ${countdown(state.lockedMs)}." else state.message,
                Modifier.width(padW).height(40.dp).padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = c.error,
                textAlign = TextAlign.Center,
            )
            val enabled = state.lockedMs <= 0 && !state.checking
            Column(verticalArrangement = Arrangement.spacedBy(Gap), horizontalAlignment = Alignment.CenterHorizontally) {
                for (row in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    for (col in 0 until 3) {
                        val d = state.digits[row * 3 + col]
                        Key(d.toString(), keyW, keyH, enabled) { onDigit(d) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    Key("⌫", keyW, keyH, enabled, onClick = onBackspace)
                    Key(state.digits[9].toString(), keyW, keyH, enabled) { onDigit(state.digits[9]) }
                    OkKey(keyW, keyH, enabled, onSubmit)
                }
            }
            if (movable) {
                Row(Modifier.width(padW).padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    MoveButton("‹", visible = state.position != PadPosition.Left) {
                        onMove(if (state.position == PadPosition.Right) PadPosition.Center else PadPosition.Left)
                    }
                    MoveButton("›", visible = state.position != PadPosition.Right) {
                        onMove(if (state.position == PadPosition.Left) PadPosition.Center else PadPosition.Right)
                    }
                }
            }
        }
        VersionLine(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }
}

@Composable
private fun VersionLine(modifier: Modifier) = Text(
    "Guard v${VersionName.of(BuildConfig.REPO_VERSION, BuildConfig.RELEASES)}", modifier,
    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoveButton(text: String, visible: Boolean, onClick: () -> Unit) {
    if (!visible) {
        Spacer(Modifier.size(48.dp))
        return
    }
    FilledTonalIconButton(onClick, Modifier.size(48.dp)) { Text(text, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Key(text: String, w: Dp, h: Dp, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.size(w, h), enabled = enabled,
        contentPadding = PaddingValues(0.dp),
    ) { Text(text, fontSize = (h.value * 0.38f).sp, fontWeight = FontWeight.Medium) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OkKey(w: Dp, h: Dp, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.size(w, h), enabled = enabled,
        contentPadding = PaddingValues(0.dp),
    ) { Text("OK", fontSize = (h.value * 0.3f).sp, fontWeight = FontWeight.Bold) }
}

/** A different shape for each digit, in turn. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val DotShapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
    MaterialShapes.Pentagon, MaterialShapes.Puffy, MaterialShapes.Gem, MaterialShapes.Burst, MaterialShapes.Cookie6Sided,
)

/**
 * One shape per digit typed. The row stays centered, so each new digit pushes the earlier ones aside with a spring while
 * it pops in. Deleting a digit slides the rest back. [width] is the room there is, so a long PIN squeezes together.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PinDots(count: Int, width: Dp) {
    val c = MaterialTheme.colorScheme
    val colors = listOf(c.primary, c.tertiary, c.secondary)
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Dp>()
    Box(Modifier.width(width).height(28.dp), contentAlignment = Alignment.Center) {
        val step = if (count > 1) minOf(30.dp, (width - 22.dp) / (count - 1)) else 30.dp
        repeat(count) { i ->
            androidx.compose.runtime.key(i) {
                val x by animateDpAsState(step * (i - (count - 1) / 2f), spec, label = "dot")
                val scale = remember { Animatable(0f) }
                LaunchedEffect(Unit) { scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
                Box(
                    Modifier.offset(x = x).size(22.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                        .clip(DotShapes[i % DotShapes.size].toShape()).background(colors[i % colors.size]),
                )
            }
        }
    }
}

/** Where removal stands, for the dialogs on the home page. */
sealed interface RemovalUi {
    data object Idle : RemovalUi
    data object Confirm : RemovalUi
    data object Working : RemovalUi
    /** The server could not be told. The Guard will not be around to tell it later. */
    data class ServerUnreachable(val reason: String) : RemovalUi
}

/**
 * What the unlocked screen shows. [canRemove] is only true after the hidden taps and a second correct PIN. [addresses] is the
 * Server's address list the Guard holds, empty while it is not paired (the card is then left out).
 */
data class UnlockedState(val blocksInstalls: Boolean, val overrideLeftMs: Long, val canRemove: Boolean, val removal: RemovalUi, val addresses: List<String> = emptyList())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnlockedScreen(
    state: UnlockedState,
    onAllowInstalls: () -> Unit,
    onSaveAddresses: (text: String, done: (AddressSaveResult) -> Unit) -> Unit,
    onTitleTap: () -> Unit,
    onRemoveClick: () -> Unit,
    onRemoveConfirm: () -> Unit,
    onRemoveAnyway: () -> Unit,
    onRemovalDismiss: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
            // Ten quick taps here are the way to the hidden removal screen. Nothing shows that the title can be tapped.
            Title(
                Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTitleTap),
                size = 52.sp,
            )
            // Room for the title above and the version below; the cards scroll when the screen is too short for them.
            Column(
                Modifier.align(Alignment.Center).padding(vertical = 80.dp).widthIn(max = 460.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp),
                    colors = CardDefaults.cardColors(containerColor = c.secondaryContainer, contentColor = c.onSecondaryContainer),
                ) {
                    Column(Modifier.padding(24.dp)) {
                        Text("Installs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when {
                                state.overrideLeftMs > 0 -> "Allowed for ${countdown(state.overrideLeftMs)} more, then blocked again."
                                !state.blocksInstalls -> "Not blocked by this device's policy."
                                else -> "Blocked."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (state.blocksInstalls && state.overrideLeftMs <= 0) {
                            Spacer(Modifier.height(20.dp))
                            Button(onAllowInstalls, shapes = ButtonDefaults.shapes()) { Text("Allow installs for 5 minutes") }
                        }
                    }
                }
                if (state.addresses.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    AddressesCard(state.addresses, onSaveAddresses)
                }
                if (state.canRemove) {
                    Spacer(Modifier.height(16.dp))
                    Card(
                        Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp),
                        colors = CardDefaults.cardColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer),
                    ) {
                        Column(Modifier.padding(24.dp)) {
                            Text("Remove Guard", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text("Unblocks every app and takes this device off the server.", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onRemoveClick, shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.onError),
                            ) { Text("Remove Guard") }
                        }
                    }
                }
            }
            VersionLine(Modifier.align(Alignment.BottomCenter))
        }
    }
    when (val r = state.removal) {
        RemovalUi.Idle -> Unit
        RemovalUi.Confirm -> AlertDialog(
            onDismissRequest = onRemovalDismiss,
            title = { Text("Remove Guard?") },
            text = { Text("Every app is unblocked, the server is told this device is gone, and Android then asks you to uninstall the Guard. Nothing manages this device afterwards.") },
            confirmButton = { TextButton(onRemoveConfirm) { Text("Remove") } },
            dismissButton = { TextButton(onRemovalDismiss) { Text("Cancel") } },
        )
        RemovalUi.Working -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Removing Guard") },
            text = { Text("Telling the server and undoing the Guard's changes. Android will ask you to confirm the uninstall.") },
            confirmButton = {},
        )
        is RemovalUi.ServerUnreachable -> AlertDialog(
            onDismissRequest = onRemovalDismiss,
            title = { Text("Can't reach the server") },
            text = { Text("The server will not learn that this device was removed, and it will keep showing under its User. Remove anyway?\n\n${r.reason}") },
            confirmButton = { TextButton(onRemoveAnyway) { Text("Remove anyway") } },
            dismissButton = { TextButton(onRemovalDismiss) { Text("Cancel") } },
        )
    }
}

/** The Server's addresses, one per line, in the order they are tried. Saving checks each new one before it is kept. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddressesCard(current: List<String>, onSave: (text: String, done: (AddressSaveResult) -> Unit) -> Unit) {
    val c = MaterialTheme.colorScheme
    var text by remember(current) { mutableStateOf(current.joinToString("\n")) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = c.secondaryContainer, contentColor = c.onSecondaryContainer),
    ) {
        Column(Modifier.padding(24.dp)) {
            Text("Server addresses", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("One per line, tried in this order. A new address is checked before it is saved.", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                text, { text = it; message = null }, Modifier.fillMaxWidth(), enabled = !busy, minLines = 2, maxLines = 6,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = if (saved) c.onSecondaryContainer else c.error)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    busy = true
                    message = null
                    onSave(text) { r ->
                        busy = false
                        saved = r is AddressSaveResult.Saved
                        message = when (r) {
                            is AddressSaveResult.Saved -> "Saved."
                            is AddressSaveResult.Refused -> r.message
                        }
                    }
                },
                enabled = !busy, shapes = ButtonDefaults.shapes(),
            ) { Text(if (busy) "Checking" else "Save") }
        }
    }
}

internal fun countdown(ms: Long): String {
    val s = (ms + 999) / 1000
    return if (s >= 60) "${s / 60} min ${s % 60} s" else "$s s"
}
