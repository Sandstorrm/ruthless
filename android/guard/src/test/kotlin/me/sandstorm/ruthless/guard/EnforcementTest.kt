package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.rules.BlockReason
import me.sandstorm.ruthless.core.rules.RuleVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun view(blocked: Map<String, BlockReason> = emptyMap(), granted: Set<String> = emptySet(), alwaysOn: Set<String> = emptySet(), restricted: Boolean = false) =
        RuleView(RuleVerdict(blocked, alwaysOn, restricted, null), granted, nextChangeAt = 0, now = 0)

    @Test fun aLimitSuspendsAnAllowedAppEvenWhenBlockedAppsAreHidden() {
        val p = policy(SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST)) // Hidden is the default behaviour.
        val d = desiredStates(p, apps, setOf("guard"), view(blocked = mapOf("a" to BlockReason.DAILY_LIMIT)))
        assertEquals(Desired.SUSPENDED, d["a"])
        assertEquals(Desired.ALLOWED, d["b"])
    }

    @Test fun aGrantBeatsAPolicyBlockAndALimit() {
        val p = policy(SharedPolicy(version = 1, apps = setOf("a"))) // Whitelist: b is blocked.
        val d = desiredStates(p, apps, setOf("guard"), view(blocked = mapOf("a" to BlockReason.DAILY_LIMIT), granted = setOf("a", "b")))
        assertEquals(Desired.ALLOWED, d["a"])
        assertEquals(Desired.ALLOWED, d["b"])
    }

    @Test fun aPolicyBlockStaysEvenForAnAlwaysOnApp() {
        val p = policy(SharedPolicy(version = 1, apps = setOf("a"), alwaysOnApps = setOf("b")))
        val d = desiredStates(p, apps, setOf("guard"), view(alwaysOn = setOf("b")))
        assertEquals(Desired.HIDDEN, d["b"])
    }

    @Test fun aRestrictedDaySuspendsEverythingButAlwaysOnAndGrantedApps() {
        val p = policy(SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST, alwaysOnApps = setOf("a")))
        val d = desiredStates(p, apps, setOf("guard"), view(alwaysOn = setOf("a"), granted = setOf("gallery"), restricted = true))
        assertEquals(Desired.ALLOWED, d["a"])
        assertEquals(Desired.SUSPENDED, d["b"])
        assertEquals(Desired.ALLOWED, d["gallery"])
    }

    @Test fun theSignatureOnlyChangesWhenSomeAppStateCan() {
        val a = view(blocked = mapOf("a" to BlockReason.DAILY_LIMIT))
        assertEquals(a.signature, a.copy(nextChangeAt = 99, now = 50).signature)
        assertFalse(a.signature == view(blocked = mapOf("a" to BlockReason.DAILY_LIMIT), granted = setOf("a")).signature)
    }

    private val store = Candidate(PLAY_STORE, hasLauncherIcon = true, isSystem = true)

    @Test fun thePlayStoreIsShownUnlessThePolicyDisablesIt() {
        // The default is on: nothing set means the store is there.
        val p = policy(SharedPolicy(version = 1, apps = emptySet()))
        assertEquals(Desired.ALLOWED, desiredStates(p, listOf(store), emptySet())[PLAY_STORE])
    }

    @Test fun thePlayStoreIsHiddenByDayWhateverTheAppLists() {
        val p = policy(SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST, playStoreEnabled = false)) // Nothing blocked by the lists.
        assertEquals(Desired.HIDDEN, desiredStates(p, listOf(store), emptySet())[PLAY_STORE])
    }

    @Test fun thePlayStoreShowsWhileDockedOrWhenSwitchedOn() {
        val p = policy(SharedPolicy(version = 1, apps = emptySet(), playStoreEnabled = false)) // Whitelist, empty: the lists would block it.
        assertEquals(Desired.ALLOWED, desiredStates(p, listOf(store), emptySet(), docked = true)[PLAY_STORE])
        val on = policy(SharedPolicy(version = 1, apps = emptySet(), playStoreEnabled = true))
        assertEquals(Desired.ALLOWED, desiredStates(on, listOf(store), emptySet())[PLAY_STORE])
    }

    @Test fun dockedThePlayStoreIsOnlyShownWhileTheScreenIsOff() {
        val p = policy(SharedPolicy(version = 1, apps = emptySet(), playStoreEnabled = false))
        assertEquals(Desired.ALLOWED, desiredStates(p, listOf(store), emptySet(), docked = true, screenOn = false)[PLAY_STORE])
        assertEquals(Desired.HIDDEN, desiredStates(p, listOf(store), emptySet(), docked = true, screenOn = true)[PLAY_STORE])
        // Not docked: hidden whatever the screen does.
        assertEquals(Desired.HIDDEN, desiredStates(p, listOf(store), emptySet(), docked = false, screenOn = false)[PLAY_STORE])
        // Switched on in the policy: always there, screen or not.
        val on = policy(SharedPolicy(version = 1, apps = emptySet(), playStoreEnabled = true))
        assertEquals(Desired.ALLOWED, desiredStates(on, listOf(store), emptySet(), docked = true, screenOn = true)[PLAY_STORE])
        assertEquals(Desired.ALLOWED, desiredStates(on, listOf(store), emptySet(), docked = false, screenOn = true)[PLAY_STORE])
    }

    @Test fun installsAreOnlyLiftedWhileDockedWithTheScreenOff() {
        assertTrue(installsLifted(docked = true, screenOn = false))
        assertFalse(installsLifted(docked = true, screenOn = true))
        assertFalse(installsLifted(docked = false, screenOn = false))
        assertFalse(installsLifted(docked = false, screenOn = true))
    }

    @Test fun anOpenPlayStoreStillObeysARestrictedDay() {
        val p = policy(SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST, playStoreEnabled = false))
        val d = desiredStates(p, listOf(store), emptySet(), view(restricted = true), docked = true)
        assertEquals(Desired.SUSPENDED, d[PLAY_STORE])
    }

    @Test fun theBlockReasonFollowsTheOrderOfPrecedence() {
        val lists = policy(SharedPolicy(version = 1, apps = setOf("a"))) // Whitelist: b is blocked by the lists.
        val limit = view(blocked = mapOf("b" to BlockReason.DAILY_LIMIT))
        assertEquals("policy", blockReasonOf(lists, "b", limit))
        val open = policy(SharedPolicy(version = 1, mode = SharedPolicy.Mode.BLACKLIST, playStoreEnabled = false))
        assertEquals("daily_limit", blockReasonOf(open, "b", limit))
        assertEquals("restricted_day", blockReasonOf(open, "b", view(restricted = true)))
        assertEquals("schedule", blockReasonOf(open, "a", view(blocked = mapOf("a" to BlockReason.SCHEDULE))))
        assertEquals("play_store", blockReasonOf(open, PLAY_STORE, null))
        assertEquals("play_store_screen_on", blockReasonOf(open, PLAY_STORE, null, docked = true, screenOn = true))
        assertEquals("restricted_day", blockReasonOf(open, PLAY_STORE, view(restricted = true), docked = true))
    }

    @Test fun anAppThatOpenedBeforeTheBlockTookHoldIsNotFlagged() {
        assertFalse(openedAfterBlock(openedAt = 9_000, enforcedAt = 10_000))
        assertFalse(openedAfterBlock(openedAt = 11_500, enforcedAt = 10_000)) // Inside the grace while it is being applied.
        assertEquals(true, openedAfterBlock(openedAt = 12_500, enforcedAt = 10_000))
    }
}
