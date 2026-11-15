package me.sandstorm.ruthless.admin.policy

import androidx.compose.runtime.Composable

/**
 * Contract for the User screen: the User's own policy editor (everything the panel's User page edits: apps, rules, daily
 * limits and windows, volume, PIN, restrictions, with the Save bar), rendered as list content. The Policy work replaces this
 * stub; keep this signature. It is a LazyListScope extension so the User screen can put it in its own list.
 */
fun androidx.compose.foundation.lazy.LazyListScope.userPolicySection(userId: String) {
    item { androidx.compose.material3.Text("User policy: not built yet") }
}
