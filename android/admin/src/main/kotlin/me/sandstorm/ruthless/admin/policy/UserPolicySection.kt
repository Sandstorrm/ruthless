package me.sandstorm.ruthless.admin.policy

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListScope

/**
 * Contract for the User screen: the User's own policy editor (everything the panel's User page edits: apps, rules, daily limits and
 * windows, volume, docking, PIN, with the Save bar), rendered as list content. It is a LazyListScope extension so the User screen can
 * put it in its own list. It adds the settings groups (the first headed "Overrides for this User"), the app list, and, while there are
 * unsaved edits, a Save bar that sticks to the top of the list. It adds no "Policy" heading of its own. The draft lives in
 * [PolicyEditors], so it survives the list scrolling the editor away.
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.userPolicySection(userId: String) {
    val state = PolicyEditors.of(Scope.User(userId))
    item(key = "policy:user:$userId:effects") { PolicyEffects(state) }
    // Always there (it has no height while nothing is unsaved), so it appearing does not move the list.
    stickyHeader(key = "policy:user:$userId:save") { PolicySaveBar(state, fromTop = true) }
    policyEditorItems(state)
}
