package me.sandstorm.ruthless.admin.policy

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ports of server/src/lib/policy-levels.test.ts: the two must behave identically. */
class PolicyLevelsTest {
    private val whitelist = SharedPolicy.Mode.WHITELIST
    private val blacklist = SharedPolicy.Mode.BLACKLIST

    @Test fun readsBlockedAllowedAndAlwaysInBothModes() {
        assertEquals(SharedLevel.Allowed, sharedLevelOf(whitelist, listOf("a"), emptyList(), "a"))
        assertEquals(SharedLevel.Always, sharedLevelOf(whitelist, listOf("a"), listOf("a"), "a"))
        assertEquals(SharedLevel.Blocked, sharedLevelOf(whitelist, emptyList(), listOf("a"), "a"))
        assertEquals(SharedLevel.Blocked, sharedLevelOf(blacklist, listOf("a"), emptyList(), "a"))
        assertEquals(SharedLevel.Allowed, sharedLevelOf(blacklist, emptyList(), emptyList(), "a"))
    }

    @Test fun writesEachLevelIntoTheRightListsForTheMode() {
        assertEquals(SharedLists(listOf("a"), listOf("a")), withSharedLevel(whitelist, emptyList(), emptyList(), listOf("a"), SharedLevel.Always))
        assertEquals(SharedLists(emptyList(), emptyList()), withSharedLevel(whitelist, listOf("a"), listOf("a"), listOf("a"), SharedLevel.Blocked))
        assertEquals(SharedLists(emptyList(), emptyList()), withSharedLevel(blacklist, listOf("a"), emptyList(), listOf("a"), SharedLevel.Allowed))
        assertEquals(SharedLists(listOf("a", "b"), emptyList()), withSharedLevel(blacklist, emptyList(), emptyList(), listOf("a", "b"), SharedLevel.Blocked))
    }

    private val sharedAlways = listOf("s")
    private val cases: List<Map<String, UserLevel>> = listOf(
        emptyMap(),
        mapOf("a" to UserLevel.Allow),
        mapOf("a" to UserLevel.Block),
        mapOf("a" to UserLevel.Always),
        mapOf("s" to UserLevel.Allow),
        mapOf("s" to UserLevel.Always),
        mapOf("s" to UserLevel.Block),
        mapOf("a" to UserLevel.Always, "b" to UserLevel.Block, "s" to UserLevel.Allow, "c" to UserLevel.Allow),
    )

    private fun policyOf(doc: UserDoc) = UserPolicy(version = 1, whitelist = doc.whitelist.toSet(), blacklist = doc.blacklist.toSet(), alwaysOnApps = doc.alwaysOnApps?.toSet())

    @Test fun roundTripsEveryCombinationThroughTheStoredLists() {
        for (levels in cases) assertEquals(levels, userLevelsFrom(policyOf(userDocFrom(levels, sharedAlways)), sharedAlways))
    }

    @Test fun keepsFollowingTheSharedAlwaysOnListUnlessAChoiceMakesItDiffer() {
        assertNull(userDocFrom(mapOf("a" to UserLevel.Allow), sharedAlways).alwaysOnApps)
        assertNull(userDocFrom(mapOf("s" to UserLevel.Always), sharedAlways).alwaysOnApps)
        assertEquals(listOf("a", "s"), userDocFrom(mapOf("a" to UserLevel.Always), sharedAlways).alwaysOnApps)
        assertEquals(emptyList<String>(), userDocFrom(mapOf("s" to UserLevel.Allow), sharedAlways).alwaysOnApps)
    }

    @Test fun allowsAnAlwaysAppEvenWhenTheSharedPolicyBlocksIt() {
        assertEquals(listOf("a"), userDocFrom(mapOf("a" to UserLevel.Always), emptyList()).whitelist)
    }

    private fun app(id: String, launchable: Boolean, system: Boolean) = AppRow(id, id.uppercase(), launchable, system)

    @Test fun unlistedRowsSkipIdsTheListAlreadyHas() {
        assertEquals(listOf(AppRow("b", "b", launchable = false, system = true, unknown = true)), unlistedRows(listOf("a", "b"), listOf(app("a", true, false)), emptyList()))
    }

    @Test fun anIdNobodyReportedIsASystemAppWithNoIconSoTheSystemAppsFilterHidesIt() {
        val row = unlistedRows(listOf("api35"), emptyList(), emptyList()).single()
        assertTrue(!row.launchable && row.system)
    }

    @Test fun keepsTheRealFlagsOfAnAppOnlyOtherDevicesReported() {
        assertEquals(listOf(app("x", true, false), app("y", false, true)), unlistedRows(listOf("x", "y"), emptyList(), listOf(app("x", true, false), app("y", false, true))))
    }

    @Test fun listsEachIdOnce() {
        assertEquals(1, unlistedRows(listOf("a", "a"), emptyList(), emptyList()).size)
    }

    @Test fun appsWithNoFriendlyNameAreTitledByTheLastPartOfThePackage() {
        assertEquals("api35", AppRow("com.x.api35", "com.x.api35", false, true).title)
        assertEquals("Chrome", AppRow("com.android.chrome", "Chrome", true, false).title)
    }

    @Test fun neverBlockedPackagesGetNoRow() {
        assertTrue(isNeverBlocked("me.sandstorm.ruthless.guard") && isNeverBlocked("android") && !isNeverBlocked("com.x"))
    }
}
