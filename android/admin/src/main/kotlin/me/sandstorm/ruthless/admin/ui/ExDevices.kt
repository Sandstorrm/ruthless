package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// Pieces the device and pairing dialogs need that the shared kit does not have. They could be promoted into Expressive.kt.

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
fun ConnectedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, icons: List<ImageVector?> = emptyList()) {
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
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                icons.getOrNull(i)?.let {
                    Icon(it, contentDescription = null, Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                }
                Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** A wavy bar that never ends with a line of [text] under it: "waiting for something to show up". */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyWaiting(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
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

/**
 * The picture of a pairing: a big burst with a check springing in, with a few smaller shapes around it popping with it,
 * and [message] under it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PairedCelebration(message: String, modifier: Modifier = Modifier) {
    val turn = rememberTurn(14)
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(200.dp).bounceIn(), contentAlignment = Alignment.Center) {
            val scheme = MaterialTheme.colorScheme
            Blob(MaterialShapes.Cookie6Sided, 56.dp, scheme.tertiaryContainer, Alignment.TopEnd, 0.dp, 8.dp, -turn * 1.5f)
            Blob(MaterialShapes.Flower, 44.dp, scheme.secondaryContainer, Alignment.BottomStart, 8.dp, (-4).dp, turn * 2f)
            Blob(MaterialShapes.Sunny, 34.dp, scheme.tertiary, Alignment.BottomEnd, (-14).dp, (-18).dp, turn)
            Blob(MaterialShapes.Clover4Leaf, 30.dp, scheme.secondary, Alignment.TopStart, 18.dp, 20.dp, -turn)
            Blob(MaterialShapes.SoftBurst, 136.dp, scheme.primary, Alignment.Center, 0.dp, 0.dp, turn * 0.5f)
            Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(64.dp), tint = scheme.onPrimary)
        }
        Text("Paired", style = MaterialTheme.typography.headlineLargeEmphasized, fontWeight = FontWeight.Bold)
        Text(
            message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(),
        )
    }
}
