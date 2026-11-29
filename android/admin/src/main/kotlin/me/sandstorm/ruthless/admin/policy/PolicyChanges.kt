package me.sandstorm.ruthless.admin.policy

// How many things the Save bar says have changed: one for each setting that differs from what is saved, and one for each app
// whose access or timers differ. Only for display; whether there is anything to save is PolicyEditorState.dirty.

/** Timers without their window ids (ids are made up when a template is read), or null when they set nothing. */
private fun AppTimers?.essence(): Any? =
    this?.takeIf { it.limit != null || it.windows.isNotEmpty() }?.let { t -> t.limit to t.windows.map { it.essence() } }

private fun TimeWindow.essence() = listOf(mode, days.sorted(), from, to)

private fun UserAppTimers?.essence(): Any? =
    this?.takeIf { it.limit != UserLimit.Default || it.off.isNotEmpty() || it.own.isNotEmpty() }?.let { t -> Triple(t.limit, t.off.sorted(), t.own.map { it.essence() }) }

private fun <V> changedKeys(now: Map<String, V>, before: Map<String, V>, essence: (V?) -> Any?): Set<String> =
    (now.keys + before.keys).filterTo(HashSet()) { essence(now[it]) != essence(before[it]) }

private fun symmetricDifference(a: Collection<String>, b: Collection<String>): Set<String> {
    val x = a.toSet()
    val y = b.toSet()
    return (x - y) + (y - x)
}

fun countChanges(draft: Draft, saved: Draft): Int {
    val settings = listOf(
        draft.mode != saved.mode,
        draft.blockedBehaviour != saved.blockedBehaviour,
        draft.newAccess != saved.newAccess,
        draft.userNewLevel != saved.userNewLevel,
        draft.sharedInstalls != saved.sharedInstalls,
        draft.userInstalls != saved.userInstalls,
        draft.sharedSwitching != saved.sharedSwitching,
        draft.userSwitching != saved.userSwitching,
        draft.sharedReset != saved.sharedReset,
        draft.userReset != saved.userReset,
        draft.sharedVolume != saved.sharedVolume,
        draft.userVolume != saved.userVolume,
        draft.sharedDocking != saved.sharedDocking,
        draft.userDocking != saved.userDocking,
        draft.newTimers.essence() != saved.newTimers.essence(),
        // A custom template with nothing set is not the same as following the shared one.
        (draft.userNewTimers == null) != (saved.userNewTimers == null) || draft.userNewTimers.essence() != saved.userNewTimers.essence(),
        draft.pinMode != saved.pinMode || (draft.pinMode == PinMode.On && draft.pinDigits != saved.pinDigits),
    ).count { it }
    val apps = symmetricDifference(draft.listed, saved.listed) +
        symmetricDifference(draft.sharedAlwaysOn, saved.sharedAlwaysOn) +
        changedKeys(draft.levels, saved.levels) { it ?: UserLevel.Default } +
        changedKeys(draft.timers, saved.timers) { it.essence() } +
        changedKeys(draft.userTimers, saved.userTimers) { it.essence() }
    return settings + apps.size
}
