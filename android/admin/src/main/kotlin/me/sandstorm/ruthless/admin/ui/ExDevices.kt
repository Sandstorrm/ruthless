package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Pieces the device and pairing sheets need that the shared kit does not have. They could be promoted into Expressive.kt.

/** Scales from 60 % up with a lively overshoot, and again whenever [key] changes. For a QR tile and a celebration. */
@Composable
fun Modifier.bounceIn(key: Any? = Unit): Modifier {
    val s = remember(key) { Animatable(0.6f) }
    LaunchedEffect(key) { s.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
    return graphicsLayer {
        scaleX = s.value
        scaleY = s.value
        alpha = ((s.value - 0.6f) / 0.25f).coerceIn(0f, 1f)
    }
}

/**
 * A connected group of toggle buttons that picks one of [options] (the Expressive replacement of a segmented control).
 * The buttons share the width, touch each other and morph to a rounder shape when pressed or selected.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = selected == i,
                onCheckedChange = { if (it) onSelect(i) },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(label, style = MaterialTheme.typography.titleSmallEmphasized, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** A wavy bar that never ends with a line of [text] under it: "waiting for something to show up". */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyWaiting(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Screenshot tooling freezes endless animations (see rememberTurn).
        if (MotionOverride.still) LinearWavyProgressIndicator(progress = { 0.6f }, modifier = Modifier.fillMaxWidth(), waveSpeed = 0.dp)
        else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The morphing loading shape, frozen when screenshot tooling asks for no endless motion. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapeSpinner(modifier: Modifier = Modifier) {
    if (MotionOverride.still) LoadingIndicator(progress = { 0.35f }, modifier = modifier) else LoadingIndicator(modifier)
}

/** A filled button in the error colors, with the Expressive shape morph, for removing things. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExDangerButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(
        onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 56.dp), enabled = enabled, shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        contentPadding = ButtonDefaults.contentPaddingFor(56.dp), content = content,
    )
}

/** The question before something is removed: a shape with [icon], the question big, and two full-width buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DangerConfirm(title: String, text: String, confirmLabel: String, icon: ImageVector, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(44.dp),
        icon = {
            Box(Modifier.size(80.dp).clip(MaterialShapes.SoftBurst.toShape()).background(scheme.errorContainer), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, Modifier.size(36.dp), tint = scheme.onErrorContainer)
            }
        },
        title = { Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodyLarge) } },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExDangerButton(onClick = { onDismiss(); onConfirm() }, modifier = Modifier.fillMaxWidth()) { Text(confirmLabel, style = MaterialTheme.typography.titleMediumEmphasized) }
                ExTonalButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel", style = MaterialTheme.typography.titleMedium) }
            }
        },
    )
}

/** A soft filled text field: a rounded block with no outline and no underline. An [error] takes the label's place, inside the block. */
@Composable
fun SoftTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        // The error is said in the label, so it stays in sight when the keyboard or a bar covers what is under the field.
        label = { Text(error ?: label) },
        singleLine = true,
        isError = error != null,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        textStyle = MaterialTheme.typography.titleLarge,
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceContainerHighest, unfocusedContainerColor = scheme.surfaceContainerHighest, errorContainerColor = scheme.errorContainer,
            errorTextColor = scheme.onErrorContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
    )
}

/** The shape of item [index] of [count] in a connected list group: big corners at the two ends, small ones between items. */
fun groupShape(index: Int, count: Int, outer: Dp = 28.dp, inner: Dp = 6.dp): RoundedCornerShape {
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** A quiet rounded note: an icon and a sentence. */
@Composable
fun NoteCard(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The picture of a pairing: a big burst with a check springing in, with a few smaller shapes around it popping with it,
 * and [message] under it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PairedCelebration(message: String, modifier: Modifier = Modifier) {
    val turn = rememberTurn(14)
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(200.dp).bounceIn(), contentAlignment = Alignment.Center) {
            val scheme = MaterialTheme.colorScheme
            Blob(MaterialShapes.Cookie6Sided, 56.dp, scheme.tertiaryContainer, Alignment.TopEnd, 0.dp, 8.dp, -turn * 1.5f)
            Blob(MaterialShapes.Flower, 44.dp, scheme.secondaryContainer, Alignment.BottomStart, 8.dp, (-4).dp, turn * 2f)
            Blob(MaterialShapes.Sunny, 34.dp, scheme.tertiary, Alignment.BottomEnd, (-14).dp, (-18).dp, turn)
            Blob(MaterialShapes.Clover4Leaf, 30.dp, scheme.secondary, Alignment.TopStart, 18.dp, 20.dp, -turn)
            Box(Modifier.size(136.dp).graphicsLayer { rotationZ = turn * 0.5f }.clip(MaterialShapes.SoftBurst.toShape()).background(scheme.primary))
            Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(64.dp), tint = scheme.onPrimary)
        }
        Text("Paired", style = MaterialTheme.typography.displaySmallEmphasized, fontWeight = FontWeight.Bold)
        Text(
            message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
    }
}
