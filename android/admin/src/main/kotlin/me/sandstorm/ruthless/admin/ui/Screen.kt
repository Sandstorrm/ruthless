package me.sandstorm.ruthless.admin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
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
        topBar = {
            val tone = LocalScreenTone.current
            // The header wears the page's tone, with shapes turning behind the title; it shrinks to a slim bar as the list scrolls.
            HeroBackdrop(tone) {
                LargeFlexibleTopAppBar(
                    title = { Text(title, fontWeight = FontWeight.Bold) },
                    subtitle = subtitle?.let { { Text(it) } },
                    navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = tone.onContainer(),
                        subtitleContentColor = tone.onContainer().copy(alpha = 0.8f), navigationIconContentColor = tone.onContainer(), actionIconContentColor = tone.onContainer(),
                    ),
                    expandedHeight = if (subtitle != null) 176.dp else 136.dp,
                    scrollBehavior = scroll,
                )
            }
        },
    ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { content(PaddingValues(0.dp)) } }
}

/** The tone of the page header. The root sets it per tab (Home primary, Policy tertiary, Logs secondary), as the panel's pages are. */
val LocalScreenTone = androidx.compose.runtime.compositionLocalOf { Tone.Primary }
