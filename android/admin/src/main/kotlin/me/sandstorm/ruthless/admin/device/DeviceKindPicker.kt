package me.sandstorm.ruthless.admin.device

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.ui.ExpressiveShapes
import me.sandstorm.ruthless.admin.ui.springPress

/** A clearly different shape for each kind: cookie, clover, sunny, flower. */
private val KIND_SHAPES = listOf(ExpressiveShapes[0], ExpressiveShapes[3], ExpressiveShapes[2], ExpressiveShapes[1])

/**
 * Picks a device's kind (phone, tablet, laptop, desktop): each kind is an icon on its own cookie shape; the chosen one turns
 * primary and grows with a spring. Used by the device dialog's Settings tab and the pairing form.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeviceKindPicker(selected: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DEVICE_KINDS.forEachIndexed { i, kind ->
            val on = selected == kind
            val interaction = remember { MutableInteractionSource() }
            val bg by animateColorAsState(if (on) scheme.primary else scheme.onSurface.copy(alpha = 0.1f), MaterialTheme.motionScheme.defaultEffectsSpec(), label = "kind-bg")
            val fg by animateColorAsState(if (on) scheme.onPrimary else scheme.onSurfaceVariant, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "kind-fg")
            val grow by animateFloatAsState(if (on) 1.1f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "kind-grow")
            Column(
                Modifier.weight(1f).springPress(interaction).clip(RoundedCornerShape(24.dp))
                    .selectable(selected = on, interactionSource = interaction, indication = ripple(), role = Role.RadioButton, onClick = { onPick(kind) })
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(60.dp).graphicsLayer { scaleX = grow; scaleY = grow }.clip(KIND_SHAPES[i % KIND_SHAPES.size].toShape()).background(bg), contentAlignment = Alignment.Center) {
                    Icon(deviceIcon(kind), contentDescription = null, Modifier.size(28.dp), tint = fg)
                }
                Text(deviceKindLabel(kind), style = if (on) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}
