package me.sandstorm.ruthless.admin.policy

import kotlin.random.Random
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.SharedPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

/** The count the Save bar shows. */
class PolicyChangesTest {
    private val apps = listOf("com.a", "com.b", "com.c").map { InstalledApp(it, it, launchable = true, system = false) }
    private val saved = SavedPolicy(Scope.Shared, SharedPolicy(version = 1, apps = linkedSetOf("com.a"), pin = "1234"), null, apps, emptyList(), emptySet(), PinState("1234"))
    private val start = initialDraft(saved, Random(1))

    @Test fun nothingChangedCountsNothing() {
        // The template windows get new ids each time the saved policy is read; that is not a change.
        assertEquals(0, countChanges(initialDraft(saved, Random(2)), start))
    }

    @Test fun eachSettingAndEachAppCountsOnce() {
        assertEquals(2, countChanges(start.copy(mode = SharedPolicy.Mode.BLACKLIST, sharedSwitching = false), start))
        assertEquals(2, countChanges(start.setShared(listOf("com.b", "com.c"), SharedLevel.Always), start))
        // Access and timers of the same app are one change.
        assertEquals(1, countChanges(start.setShared(listOf("com.b"), SharedLevel.Always).copy(timers = mapOf("com.b" to AppTimers(10))), start))
        assertEquals(1, countChanges(start.copy(pinDigits = "9999"), start))
    }
}
