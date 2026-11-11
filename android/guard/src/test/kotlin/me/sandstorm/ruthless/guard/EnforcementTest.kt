package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.mergePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EnforcementTest {
    private val apps = listOf(
        Candidate("a", hasLauncherIcon = true, isSystem = false),
        Candidate("b", hasLauncherIcon = true, isSystem = false),
        Candidate("gallery", hasLauncherIcon = true, isSystem = true),
        Candidate("service", hasLauncherIcon = false, isSystem = true),
        Candidate("guard", hasLauncherIcon = true, isSystem = false),
    )

    private fun policy(shared: SharedPolicy, user: UserPolicy = UserPolicy(version = 1)) = mergePolicy(shared, user)

    @Test fun whitelistBlocksEverythingNotListedAndHidesByDefault() {
        val d = desiredStates(policy(SharedPolicy(version = 1, apps = setOf("a"))), apps, protected = setOf("guard"))
        assertEquals(Desired.ALLOWED, d["a"])
        assertEquals(Desired.HIDDEN, d["b"])
        assertEquals(Desired.HIDDEN, d["gallery"])
    }

    @Test fun greyedBehaviourSuspendsInsteadOfHiding() {
        val shared = SharedPolicy(version = 1, apps = setOf("a"), blockedBehaviour = SharedPolicy.BlockedBehaviour.GREYED)
        assertEquals(Desired.SUSPENDED, desiredStates(policy(shared), apps, emptySet())["b"])
    }

    @Test fun protectedAppsAreNeverTouched() {
        val d = desiredStates(policy(SharedPolicy(version = 1)), apps, protected = setOf("guard"))
        assertFalse("guard" in d)
    }

    @Test fun systemAppsWithoutIconAreLeftAloneUnlessShown() {
        val shared = SharedPolicy(version = 1)
        assertFalse("service" in desiredStates(policy(shared), apps, emptySet()))
        assertEquals(Desired.HIDDEN, desiredStates(policy(shared.copy(showSystemApps = true)), apps, emptySet())["service"])
    }

    @Test fun userListsOverrideTheSharedMode() {
        val shared = SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST, apps = setOf("a"))
        val user = UserPolicy(version = 1, whitelist = setOf("a"), blacklist = setOf("b"))
        val d = desiredStates(policy(shared, user), apps, emptySet())
        assertEquals(Desired.ALLOWED, d["a"])
        assertEquals(Desired.HIDDEN, d["b"])
        assertEquals(Desired.ALLOWED, d["gallery"])
    }

    @Test fun anEmptyOrShortAppListNeverRestoresBlockedApps() {
        assertEquals(emptyList<String>(), restorable(touched = setOf("a", "b"), listed = emptySet(), managed = emptySet()))
        assertEquals(listOf("b"), restorable(touched = setOf("a", "b"), listed = setOf("a", "b"), managed = setOf("a")))
    }
}
