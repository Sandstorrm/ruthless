package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon

// The Admin app's Material 3 Expressive kit. Every screen builds on these so the whole app moves and looks the same:
// tonal containers with big corners, turning cookie shapes, bold emphasized type, spring motion on press and on arrival.

/** Which of the theme's container colors a hero, card or badge wears. Each tab has its own, as the panel's pages do. */
enum class Tone { Primary, Secondary, Tertiary, Neutral }

@Composable
fun Tone.container(): Color = with(MaterialTheme.colorScheme) {
    when (this@container) { Tone.Primary -> primaryContainer; Tone.Secondary -> secondaryContainer; Tone.Tertiary -> tertiaryContainer; Tone.Neutral -> surfaceContainerHigh }
}

@Composable
fun Tone.onContainer(): Color = with(MaterialTheme.colorScheme) {
    when (this@onContainer) { Tone.Primary -> onPrimaryContainer; Tone.Secondary -> onSecondaryContainer; Tone.Tertiary -> onTertiaryContainer; Tone.Neutral -> onSurface }
}

/** The stronger color of the same family, for shapes drawn on the container. */
@Composable
fun Tone.accent(): Color = with(MaterialTheme.colorScheme) {
    when (this@accent) { Tone.Primary -> primary; Tone.Secondary -> secondary; Tone.Tertiary -> tertiary; Tone.Neutral -> outline }
}

/** Cycles through the tones by position, so a list of cards is not one flat color (the panel does the same with `data-tone`). */
fun toneAt(index: Int): Tone = when (index.mod(3)) { 0 -> Tone.Primary; 1 -> Tone.Secondary; else -> Tone.Tertiary }

/** The cookie, flower and burst shapes the Expressive library ships. Chosen by a seed so the same name always gets the same one. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val ExpressiveShapes: List<RoundedPolygon> = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
    MaterialShapes.Cookie12Sided, MaterialShapes.Puffy, MaterialShapes.Cookie6Sided, MaterialShapes.Pentagon, MaterialShapes.Gem,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun shapeFor(seed: String): RoundedPolygon = ExpressiveShapes[(seed.hashCode() and 0x7fffffff) % ExpressiveShapes.size]

/** Debug builds can freeze the endless shape rotation (the `still` launch extra). */
object MotionOverride {
    @Volatile var still = false
}

/** A rotation that never stops: [seconds] for a full turn. Use with `graphicsLayer { rotationZ = turn }`. */
@Composable
fun rememberTurn(seconds: Int = 40, reverse: Boolean = false): Float {
    // Screenshot tooling freezes the shapes: endless animation also stops `uiautomator` from ever seeing an idle screen.
    if (MotionOverride.still) return 0f
    val t = rememberInfiniteTransition(label = "turn")
    val v by t.animateFloat(0f, 360f, infiniteRepeatable(tween(seconds * 1000, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    return if (reverse) -v else v
}

/** A big slowly turning shape in [color], clipped to the box it is drawn in. Offsets push it out past the edge. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.Blob(shape: RoundedPolygon, size: Dp, color: Color, align: Alignment, x: Dp, y: Dp, rotation: Float) {
    Box(
        // Takes no part in sizing the parent: it matches whatever size the content gives it, then draws past its edges.
        Modifier.matchParentSize().wrapContentSize(align, unbounded = true).offset(x, y).size(size).graphicsLayer { rotationZ = rotation }
            .clip(shape.toShape()).background(color),
    )
}

/**
 * The backdrop of a page header: a [tone] container with turning shapes in its own family, clipped to big corners.
 * [Screen] puts it behind the top bar; use it directly for a hero inside a list.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HeroBackdrop(tone: Tone, modifier: Modifier = Modifier, corner: Dp = 40.dp, content: @Composable BoxScope.() -> Unit) {
    val turn = rememberTurn(60)
    val accent = tone.accent()
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(tone.container()),
    ) {
        Blob(MaterialShapes.Cookie12Sided, 260.dp, accent.copy(alpha = 0.16f), Alignment.TopEnd, 70.dp, (-90).dp, turn)
        Blob(MaterialShapes.Sunny, 170.dp, accent.copy(alpha = 0.12f), Alignment.BottomEnd, (-30).dp, 60.dp, -turn * 1.3f)
        Blob(MaterialShapes.Flower, 120.dp, accent.copy(alpha = 0.10f), Alignment.CenterStart, (-60).dp, 40.dp, turn * 1.6f)
        content()
    }
}

/** A shape-cut avatar: the name's first letter on a cookie, flower or burst, in a tone chosen by the name. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapeAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 48.dp, spin: Boolean = false) {
    val tone = toneAt(name.hashCode() and 0x7fffffff)
    val turn = if (spin) rememberTurn(24) else 0f
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { rotationZ = turn }.clip(shapeFor(name).toShape()).background(tone.container()))
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tone.onContainer())
    }
}

/** An icon or glyph on a shape, for list headers and cards. [seed] picks the shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapeBadge(seed: String, tone: Tone, modifier: Modifier = Modifier, size: Dp = 48.dp, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.size(size).clip(shapeFor(seed).toShape()).background(tone.container()), contentAlignment = Alignment.Center) { content() }
}

/** Scales a little while pressed and springs back, the way Expressive components do. */
@Composable
fun Modifier.springPress(interaction: MutableInteractionSource, scale: Float = 0.97f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by androidx.compose.animation.core.animateFloatAsState(if (pressed) scale else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s }
}

/** Fades and scales a list item in with a spring, one after the other ([index] staggers up to 8 steps). */
@Composable
fun Modifier.springIn(index: Int = 0): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay((index.coerceAtMost(8) * 40).toLong())
        a.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
    }
    return graphicsLayer { alpha = a.value.coerceIn(0f, 1f); scaleX = 0.92f + 0.08f * a.value; scaleY = 0.92f + 0.08f * a.value; translationY = (1f - a.value) * 40f }
}

/**
 * The app's card: a tonal container with big corners (32 dp), bouncing on press when it has [onClick]. Default [tone] is a
 * quiet neutral surface; use the colored tones for the cards that carry meaning.
 */
@Composable
fun ExpressiveCard(
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    onClick: (() -> Unit)? = null,
    corner: Dp = 32.dp,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val color = if (tone == Tone.Neutral) MaterialTheme.colorScheme.surfaceContainerHigh else tone.container()
    val shape = RoundedCornerShape(corner)
    Surface(
        modifier.then(if (onClick != null) Modifier.springPress(interaction) else Modifier).clip(shape),
        shape = shape, color = color, contentColor = if (tone == Tone.Neutral) MaterialTheme.colorScheme.onSurface else tone.onContainer(),
    ) {
        Box(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick) else Modifier) {
            Box(Modifier.padding(contentPadding)) { content() }
        }
    }
}

/** A section heading in the emphasized label style, with room above it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, top = 12.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.defaultMinSize(minHeight = 32.dp))
        trailing()
    }
}

/** A big number with a label under it, on a tone: the panel's stat tile. */
@Composable
fun StatTile(value: String, label: String, tone: Tone, modifier: Modifier = Modifier, small: String? = null) {
    val shape = RoundedCornerShape(28.dp)
    Column(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = tone.onContainer())
            if (small != null) Text(small, style = MaterialTheme.typography.titleMedium, color = tone.onContainer().copy(alpha = 0.7f), modifier = Modifier.padding(start = 2.dp, bottom = 6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = tone.onContainer().copy(alpha = 0.8f))
    }
}

// ---- Buttons and switches: the Expressive shapes (they morph on press) and a bigger, rounder size -----------------

/** A filled button with the Expressive pressed-shape morph. Use for the main action. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 56.dp), enabled = enabled, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.contentPaddingFor(56.dp), content = content)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 56.dp), enabled = enabled, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.contentPaddingFor(56.dp), content = content)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 56.dp), enabled = enabled, shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.contentPaddingFor(56.dp), content = content)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled, shapes = ButtonDefaults.shapes(), content = content)
}


/** The Expressive switch: a check mark in the thumb when it is on. */
@Composable
fun ExSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Switch(
        checked, onCheckedChange, modifier, enabled = enabled,
        thumbContent = if (checked) ({ Icon(Icons.Filled.Check, null, Modifier.size(SwitchDefaultsIcon)) }) else null,
    )
}

private val SwitchDefaultsIcon = 16.dp
