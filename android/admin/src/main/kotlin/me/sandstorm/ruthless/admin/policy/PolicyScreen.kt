package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.sandstorm.ruthless.admin.AdminNav
import me.sandstorm.ruthless.admin.ui.Screen

/**
 * The shared Policy page (the panel's `/policy`): what applies to every User, and the apps. A User's own policy is merged over it.
 * The draft lives in [PolicyEditors], so it survives a switch to another tab and back; the Save bar is at the bottom.
 */
@Composable
fun PolicyScreen(nav: AdminNav) {
    val state = PolicyEditors.of(Scope.Shared)
    PolicyEffects(state)
    Screen(title = "Shared policy", subtitle = "Applies to every User. A User's own policy is merged over it.") {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.widthIn(max = 840.dp).fillMaxHeight().align(Alignment.TopCenter),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { policyEditorItems(state) }
            PolicySaveBar(state, Modifier.align(Alignment.BottomCenter).padding(bottom = me.sandstorm.ruthless.admin.ui.LocalDockClearance.current - 16.dp).widthIn(max = 840.dp))
        }
    }
}
