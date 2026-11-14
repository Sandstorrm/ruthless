package me.sandstorm.ruthless.core

import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.NewAppsTimer
import me.sandstorm.ruthless.core.model.NewAppsTimerWindowsInner
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.NewLevel
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.isNewApp
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.policy.newAppLevel
import me.sandstorm.ruthless.core.policy.withNewApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors server/src/lib/new-apps.test.ts. Keep the two in step. */
class NewAppsPolicyTest {
    private fun app(id: String, launchable: Boolean = true, system: Boolean = false) = InstalledApp(id, id, launchable, system)

    private fun policy(
        mode: SharedPolicy.Mode? = null,
        apps: Set<String>? = null,
        known: Set<String>? = null,
        newApps: NewApps? = null,
        alwaysOnApps: Set<String>? = null,
    ) = mergePolicy(SharedPolicy(version = 1, mode = mode, apps = apps, knownApps = known, newApps = newApps, alwaysOnApps = alwaysOnApps), UserPolicy(version = 1))

    @Test fun `a new app is blocked unless the policy says otherwise`() {
        assertEquals(NewLevel.BLOCKED, newAppLevel(policy(known = emptySet()), true, false))
        assertEquals(NewLevel.ALLOWED, newAppLevel(policy(newApps = NewApps(NewApps.Access.ALLOWED)), true, false))
    }

    @Test fun `a system app with no icon is always, whatever the setting`() {
        val p = policy(newApps = NewApps(NewApps.Access.BLOCKED))
        assertEquals(NewLevel.ALWAYS, newAppLevel(p, false, true))
        assertEquals(NewLevel.BLOCKED, newAppLevel(p, true, true))
        assertEquals(NewLevel.ALLOWED, newAppLevel(policy(newApps = NewApps(NewApps.Access.ALLOWED)), false, false))
    }

    @Test fun `nothing is new while knownApps is absent, and listed or known apps are not new`() {
        assertFalse(isNewApp(policy(), "a"))
        val p = policy(known = setOf("k"), apps = setOf("l"))
        assertFalse(isNewApp(p, "k"))
        assertFalse(isNewApp(p, "l"))
        assertTrue(isNewApp(p, "n"))
    }

    @Test fun `whitelist mode lists allowed apps, and always also puts the app in alwaysOnApps`() {
        val base = policy(apps = setOf("old"), known = setOf("old"))
        assertEquals(setOf("old"), withNewApps(base, listOf(app("old"), app("n"))).apps)
        val allowed = withNewApps(policy(apps = setOf("old"), known = setOf("old"), newApps = NewApps(NewApps.Access.ALLOWED)), listOf(app("n")))
        assertEquals(setOf("old", "n"), allowed.apps)
        val always = withNewApps(policy(apps = setOf("old"), known = setOf("old"), newApps = NewApps(NewApps.Access.ALWAYS)), listOf(app("n")))
        assertEquals(setOf("old", "n"), always.apps)
        assertEquals(setOf("n"), always.alwaysOnApps)
    }

    @Test fun `blacklist mode lists blocked apps`() {
        val blocked = withNewApps(policy(mode = SharedPolicy.Mode.BLACKLIST, apps = setOf("x"), known = emptySet()), listOf(app("n")))
        assertEquals(setOf("x", "n"), blocked.apps)
        val allowed = withNewApps(policy(mode = SharedPolicy.Mode.BLACKLIST, apps = setOf("x"), known = emptySet(), newApps = NewApps(NewApps.Access.ALLOWED)), listOf(app("n")))
        assertEquals(setOf("x"), allowed.apps)
    }

    @Test fun `the timer template gives every new app its own rules, whatever its access`() {
        val timer = NewAppsTimer(30, listOf(NewAppsTimerWindowsInner(NewAppsTimerWindowsInner.Mode.ALLOW, listOf(5, 1), "15:00", "18:00")))
        val blocked = withNewApps(policy(known = emptySet(), newApps = NewApps(NewApps.Access.BLOCKED, timer)), listOf(app("n")))
        assertEquals(emptySet<String>(), blocked.apps)
        assertEquals(2, blocked.rules.size)
        val p = withNewApps(policy(known = emptySet(), newApps = NewApps(NewApps.Access.ALLOWED, timer)), listOf(app("n"), app("sys", launchable = false, system = true)))
        assertEquals(setOf("n", "sys"), p.apps)
        assertEquals(listOf("limit:n", "window:n:new0"), p.rules.map { it.id })
        assertEquals(listOf("daily_limit", "schedule"), p.rules.map { it.type })
        assertEquals("[1,5]", p.rules[1].params["days"].toString().replace(" ", ""))
    }

    @Test fun `the Guard decides an app the way the Server would have written it`() {
        val p = withNewApps(policy(known = emptySet()), listOf(app("n"), app("sys", launchable = false, system = true)))
        assertEquals(AppAccess.BLOCKED, appAccess(p, "n"))
        assertEquals(AppAccess.ALLOWED, appAccess(p, "sys"))
        assertTrue("sys" in p.alwaysOnApps)
    }

    @Test fun `a User's own newApps wins field by field, and their timer replaces the shared one`() {
        val shared = SharedPolicy(version = 1, knownApps = emptySet(), newApps = NewApps(NewApps.Access.ALLOWED, NewAppsTimer(30)))
        val p = mergePolicy(shared, UserPolicy(version = 1, newApps = NewApps(timer = NewAppsTimer())))
        assertEquals(NewApps.Access.ALLOWED, p.newApps.access)
        assertEquals(NewAppsTimer(), p.newApps.timer)
        val always = withNewApps(mergePolicy(shared, UserPolicy(version = 1, newApps = NewApps(NewApps.Access.ALWAYS))), listOf(app("n")))
        assertTrue("n" in always.alwaysOnApps)
        assertEquals(listOf("limit:n"), always.rules.map { it.id })
        val noLimit = withNewApps(p, listOf(app("n")))
        assertTrue(noLimit.rules.isEmpty())
    }

    @Test fun `an unchanged policy comes back as it was`() {
        val p = policy(known = setOf("a"))
        assertSame(p, withNewApps(p, listOf(app("a"))))
    }
}
