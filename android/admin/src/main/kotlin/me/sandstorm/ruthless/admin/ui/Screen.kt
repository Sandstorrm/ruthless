package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A page: a large collapsing top bar with [title] (and an optional [subtitle]), a back arrow when [onBack] is set, and
 * [actions] on the right. [content] gets the padding the bar leaves; lists should use [ScreenList] and add it.
 * The page sits inside the app's navigation, so it adds no bottom bar of its own.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Screen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        // Pages draw to the bottom edge, under the floating dock (see LocalDockClearance).
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            val tone = LocalScreenTone.current
            // The header floats as a card in the page's tone with shapes turning behind the title; it shrinks to a slim pill as the list
            // scrolls. Nothing is painted behind the status bar.
            HeroBackdrop(tone, Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), corner = 36.dp) {
                LargeFlexibleTopAppBar(
                    // Room under a wrapped subtitle, clear of the card's rounded corners.
                    modifier = Modifier.padding(bottom = 6.dp),
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = { Text(title, fontWeight = FontWeight.Bold) },
                    subtitle = subtitle?.let { { Text(it) } },
                    navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = tone.onContainer(),
                        subtitleContentColor = tone.onContainer().copy(alpha = 0.8f), navigationIconContentColor = tone.onContainer(), actionIconContentColor = tone.onContainer(),
                    ),
                    expandedHeight = if (subtitle != null) 152.dp else 96.dp,
                    scrollBehavior = scroll,
                )
            }
        },
    ) { padding ->
        val surface = MaterialTheme.colorScheme.surface
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            content(PaddingValues(0.dp))
            // A soft edge where the list slides under the header, instead of a hard cut.
            Box(Modifier.fillMaxWidth().height(16.dp).background(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)))))
        }
    }
}

/** The tone of the page header. The root sets it per tab (Home primary, Policy tertiary, Logs secondary), as the panel's pages are. */
val LocalScreenTone = androidx.compose.runtime.compositionLocalOf { Tone.Primary }
