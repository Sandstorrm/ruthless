package me.sandstorm.ruthless.admin.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The container and content colors of a [ChipTone], from the theme. */
@Composable
fun chipColors(tone: ChipTone): Pair<Color, Color> {
    val s = MaterialTheme.colorScheme
    return when (tone) {
        ChipTone.Info -> s.secondaryContainer to s.onSecondaryContainer
        ChipTone.Warn -> s.tertiaryContainer to s.onTertiaryContainer
        ChipTone.Bad -> s.errorContainer to s.onErrorContainer
        ChipTone.Ok -> s.primaryContainer to s.onPrimaryContainer
    }
}

/**
 * A small status pill like the panel's `.chip`: [label] in a tone, with an optional spinner ([working]) or a pulsing dot
 * ([pulse]) in front. Pass [onClick] for one that acts, like "2 flagged".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatusChip(label: String, tone: ChipTone, modifier: Modifier = Modifier, working: Boolean = false, pulse: Boolean = false, onClick: (() -> Unit)? = null) {
    val (bg, fg) = chipColors(tone)
    val body: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (working) {
                LoadingIndicator(Modifier.size(20.dp), color = fg)
                Spacer(Modifier.width(8.dp))
            } else if (pulse) {
                val alpha by rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
                Spacer(Modifier.size(10.dp).alpha(alpha).clip(CircleShape).background(fg))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = fg)
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = CircleShape, color = bg, contentColor = fg, content = body)
    } else {
        Surface(modifier, shape = CircleShape, color = bg, contentColor = fg, content = body)
    }
}
