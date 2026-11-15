package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The small controls the policy editor is made of. Material 3 Expressive, drawn from MaterialTheme.colorScheme only.

/** A setting's name and what it does. */
@Composable
fun SettingText(title: String, hint: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (!hint.isNullOrEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A setting with an on/off [Switch] beside its text. [note] says why it is unavailable, when it is. */
@Composable
fun SwitchRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, note: String? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().selectable(selected = checked, enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingText(label, hint, Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        if (note != null && !enabled) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A setting whose choice is a [Choice] under its text. */
@Composable
fun <T> ChoiceSetting(label: String, hint: String?, options: List<ChoiceOption<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingText(label, hint)
        Choice(options, value, onChange, description = label)
        if (note != null && options.all { !it.enabled }) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

/** A setting with a [control] beside its text (a time, a number). */
@Composable
fun ValueSetting(label: String, hint: String?, modifier: Modifier = Modifier, note: String? = null, control: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingText(label, hint, Modifier.weight(1f))
            control()
        }
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp))
    }
}

/** One option of a [Choice]. [label] may wrap to two lines ("Default Allow"). */
data class ChoiceOption<T>(val value: T, val label: String, val enabled: Boolean = true)

/**
 * A segmented control like the panel's `Segmented`: one lit option, the lit one in the primary container. With [value] null
 * no option is lit (the bulk row when the apps differ). Reads as a radio group to screen readers.
 */
@Composable
fun <T> Choice(options: List<ChoiceOption<T>>, value: T?, onChange: (T) -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(50)).background(scheme.surfaceContainerHighest).padding(3.dp)
            .selectableGroup().then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (o in options) {
            val selected = o.value == value
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 40.dp).clip(RoundedCornerShape(50))
                    .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest)
                    .selectable(selected = selected, enabled = o.enabled, role = Role.RadioButton, onClick = { onChange(o.value) })
                    .semantics { stateDescription = if (selected) "Selected" else "Not selected" }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    o.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = when {
                        !o.enabled -> scheme.onSurface.copy(alpha = 0.38f)
                        selected -> scheme.onPrimaryContainer
                        else -> scheme.onSurfaceVariant
                    },
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/** The group a setting's detail lives in: a rounded, tinted box under its row, like the panel's connected subsection. */
@Composable
fun Subsection(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

/** A letter on a Material shape, coloured by the name, standing in for the app's icon (the Server only knows names). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppIcon(label: String, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val scheme = MaterialTheme.colorScheme
    val hash = label.hashCode() and 0x7fffffff
    val tones = listOf(scheme.primaryContainer to scheme.onPrimaryContainer, scheme.secondaryContainer to scheme.onSecondaryContainer, scheme.tertiaryContainer to scheme.onTertiaryContainer)
    val (bg, fg) = tones[hash % tones.size]
    val shape = APP_SHAPES[hash % APP_SHAPES.size].toShape()
    Box(modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        Text(label.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = fg, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val APP_SHAPES = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Flower, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
    MaterialShapes.Pentagon, MaterialShapes.Puffy, MaterialShapes.Gem, MaterialShapes.Cookie6Sided, MaterialShapes.Oval,
)

/** A time of day button ("HH:mm") that opens the time picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = modifier.semantics { contentDescription = "$label, $value" }, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
    if (open) {
        val parts = value.split(':')
        val state = rememberTimePickerState(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toIntOrNull() ?: 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { Box(Modifier.verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { TimePicker(state) } },
            confirmButton = { TextButton(onClick = { open = false; onChange("%02d:%02d".format(state.hour, state.minute)) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

/**
 * A whole number field that clamps to [min]..[max] as it is typed, like the panel's number inputs. It may be empty while being
 * edited; the value then stays the last good one.
 */
@Composable
fun NumberField(label: String, value: Int, onChange: (Int) -> Unit, min: Int, max: Int, modifier: Modifier = Modifier, enabled: Boolean = true, suffix: String? = null, width: androidx.compose.ui.unit.Dp = 120.dp) {
    var text by remember { mutableStateOf(value.toString()) }
    // Follow outside changes (Discard, a reload), but not the value this field just wrote.
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = value.toString() }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(5)
            text = digits
            digits.toIntOrNull()?.let { n -> onChange(n.coerceIn(min, max)).also { if (n > max || n < min) text = n.coerceIn(min, max).toString() } }
        },
        label = { Text(label) },
        suffix = suffix?.let { { Text(it) } },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.width(width),
    )
}

/** The Expressive slider with a value in percent: a thick two-part track with a gap either side of a tall thin handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PercentSlider(label: String, value: Int, onChange: (Int) -> Unit, max: Int, modifier: Modifier = Modifier, enabled: Boolean = true, step: Int = 5) {
    val interaction = remember { MutableInteractionSource() }
    val latest = rememberUpdatedState(value)
    val change = rememberUpdatedState(onChange)
    // A slider state holds its own value, so it is rebuilt when the range changes (the headphone cap's range is the media cap) and follows outside changes.
    key(max) {
        val slider = rememberSliderState(value.toFloat().coerceIn(0f, max.toFloat()), if (max % step == 0) (max / step - 1).coerceAtLeast(0) else 0, 0f..max.toFloat().coerceAtLeast(1f))
        LaunchedEffect(value) { if (slider.value != value.toFloat()) slider.value = value.toFloat().coerceIn(0f, max.toFloat()) }
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Slider(
                state = slider,
                onValueChange = { v ->
                    slider.value = v
                    val n = (Math.round(v / step) * step).coerceIn(0, max)
                    if (n != latest.value) change.value(n)
                },
                enabled = enabled,
                interactionSource = interaction,
                modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = "$value%" },
                thumb = { SliderDefaults.Thumb(interactionSource = interaction, enabled = enabled, thumbSize = DpSize(4.dp, 44.dp)) },
                track = { SliderDefaults.Track(sliderState = it, enabled = enabled) },
            )
            Text("$value%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(min = 44.dp), textAlign = TextAlign.End)
        }
    }
}

/** A small outlined chip-like label, such as "Shared". */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, border = BorderStroke(0.dp, MaterialTheme.colorScheme.secondaryContainer)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** An icon on a Material shape, for the rows that are settings and not apps (New apps, All shown apps). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapedIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialShapes.Cookie6Sided.toShape()
    Box(modifier.size(40.dp).clip(shape).background(scheme.tertiaryContainer), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(icon, contentDescription = null, tint = scheme.onTertiaryContainer)
    }
}
