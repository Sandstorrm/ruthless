package me.sandstorm.ruthless.admin.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How much room the bottom of a page must leave so its last item can scroll clear of the floating dock. Pages draw to the
 * bottom edge (content passes under the dock): add this to a list's bottom content padding ([ScreenPadding] has it), and
 * lift anything pinned to the bottom (a save bar, a floating button) by it.
 */
val LocalDockClearance = compositionLocalOf { 24.dp }

/** The height of the dock itself and the gap under it, without the system navigation inset. */
val DockHeight: Dp = 72.dp
val DockMargin: Dp = 12.dp

class DockItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/** The floating navigation dock: a pill above the content. The selected destination springs open to show its name. */
@Composable
fun FloatingDock(items: List<DockItem>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.height(DockHeight), shape = CircleShape, color = scheme.surfaceContainerHighest, shadowElevation = 12.dp) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            for (item in items) {
                val background by animateColorAsState(if (item.selected) scheme.primary else Color.Transparent, spring(stiffness = Spring.StiffnessMediumLow), label = "dock")
                val content = if (item.selected) scheme.onPrimary else scheme.onSurfaceVariant
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .springPress(interaction, 0.9f)
                        .height(56.dp)
                        .widthIn(min = 56.dp)
                        .clip(CircleShape)
                        .background(background)
                        .selectable(item.selected, interaction, ripple(), role = Role.Tab, onClick = item.onClick)
                        .semantics { contentDescription = item.label }
                        .animateContentSize(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
                        .padding(horizontal = if (item.selected) 20.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(if (item.selected) item.selectedIcon else item.icon, null, tint = content)
                    AnimatedVisibility(item.selected, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                        Text(item.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = content, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}
