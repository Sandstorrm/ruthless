package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.ui.LocalDockClearance
import me.sandstorm.ruthless.admin.ui.Screen
import me.sandstorm.ruthless.admin.ui.resetArrivals

/**
 * The shared Policy page (the panel's `/policy`): what applies to every User, and the apps. A User's own policy is merged over it.
 * The draft lives in [PolicyEditors], so it survives a switch to another tab and back; the Save bar floats above the dock.
 * A wide window has the settings and the apps side by side.
 */
@Composable
fun PolicyScreen(nav: AdminNav) {
    val state = PolicyEditors.of(Scope.Shared)
    PolicyEffects(state)
    DisposableEffect(Unit) { onDispose { resetArrivals() } }
    Screen(title = "Shared policy", subtitle = "Applies to every User. A User's own policy is merged over it.") {
        val clearance = LocalDockClearance.current
        // Room at the end for the Save bar, whether or not it is showing, so it never covers the last item for good.
        // The Save bar also stays above the keyboard.
        val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val barBottom = max(clearance - 12.dp, keyboard)
        val bottom = barBottom + 92.dp
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= 840.dp) {
                Row(
                    Modifier.widthIn(max = 1240.dp).fillMaxHeight().align(Alignment.TopCenter).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    EditorColumn(bottom, Modifier.weight(1f)) { policySettingItems(state) }
                    EditorColumn(bottom, Modifier.weight(1f)) { policyAppItems(state) }
                }
            } else {
                EditorColumn(bottom, Modifier.widthIn(max = 840.dp).align(Alignment.TopCenter).padding(horizontal = 12.dp)) { policyEditorItems(state) }
            }
            // The dock's clearance includes some air above the dock; the bar brings its own.
            PolicySaveBar(state, Modifier.align(Alignment.BottomCenter).padding(bottom = barBottom).widthIn(max = 560.dp))
        }
    }
}

@Composable
private fun EditorColumn(bottom: Dp, modifier: Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier.fillMaxHeight(),
        contentPadding = PaddingValues(top = 4.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}
