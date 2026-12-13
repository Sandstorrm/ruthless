package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// Pieces Home needed that the kit does not have yet; all of them could be promoted into it.

/**
 * The app's bottom sheet, in place of a centered dialog: very round top corners, a scrolling column with room around it.
 * While [dismissable] is false a swipe, a tap outside or Back leaves it open. [content] gets `close`, which slides the
 * sheet away and then calls [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExSheet(onDismiss: () -> Unit, dismissable: Boolean = true, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val canHide by rememberUpdatedState(dismissable)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { canHide || it != SheetValue.Hidden })
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = { if (canHide) onDismiss() }, sheetState = state,
        // A tall sheet stops under the status bar instead of sliding behind its icons.
        modifier = Modifier.statusBarsPadding(),
        shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().fadingEdges(scroll).verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content(close) }
    }
}

/** A sheet's heading: a shape badge with its icon and a big emphasized title. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExSheetTitle(title: String, tone: Tone, badge: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ShapeBadge(title, tone, size = 64.dp) { badge() }
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
    }
}

/** A filled, soft text field: very round, tonal, no outline and no underline. */
@Composable
fun ExSoftField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    errorModifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = value, onValueChange = onValueChange, label = { Text(label) }, singleLine = true,
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp), shape = RoundedCornerShape(24.dp), textStyle = MaterialTheme.typography.titleMedium,
        isError = error != null, supportingText = if (error != null) ({ Text(error, errorModifier) }) else null,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceContainerHighest, unfocusedContainerColor = scheme.surfaceContainerHighest,
            errorContainerColor = scheme.errorContainer, errorTextColor = scheme.onErrorContainer, errorLabelColor = scheme.onErrorContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
    )
}

/**
 * A segmented choice made of connected toggle buttons (the Expressive replacement for a segmented button row):
 * [options] share the width, the [selected] one is filled, and the ends are rounder than the joints.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = i == selected, onCheckedChange = { onSelect(i) },
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp), shapes = shapes,
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            ) { Text(label, style = MaterialTheme.typography.titleSmall) }
        }
    }
}

/**
 * A pick-one list as a connected group (big outer corners, small inner ones), in place of a dropdown menu. The chosen row
 * takes the primary container and a check. [leading] draws what is in front of each row.
 */
@Composable
fun <T> ExChoiceList(options: List<T>, selected: (T) -> Boolean, label: (T) -> String, onSelect: (T) -> Unit, leading: @Composable (T) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, option ->
            val chosen = selected(option)
            val top = if (i == 0) 28.dp else 6.dp
            val bottom = if (i == options.lastIndex) 28.dp else 6.dp
            val scheme = MaterialTheme.colorScheme
            val color by animateColorAsState(if (chosen) scheme.primaryContainer else scheme.surfaceContainerHighest, label = "choice")
            val interaction = remember { MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth().springPress(interaction).clip(RoundedCornerShape(top, top, bottom, bottom)).background(color)
                    .selectable(chosen, interaction, ripple(), role = Role.RadioButton) { onSelect(option) }
                    .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val content = if (chosen) scheme.onPrimaryContainer else scheme.onSurface
                leading(option)
                Text(label(option), style = MaterialTheme.typography.titleMedium, color = content, modifier = Modifier.weight(1f))
                if (chosen) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = content)
            }
        }
    }
}
