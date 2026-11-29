package me.sandstorm.ruthless.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.AppSettings
import me.sandstorm.ruthless.core.model.Restrictions
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.EffectiveRestrictions
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.isManageable
import me.sandstorm.ruthless.core.policy.mergePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors server/src/lib/merge.test.ts. Keep the two in step. */
class MergeTest {
    private fun shared(
        mode: SharedPolicy.Mode? = null,
        apps: Set<String>? = null,
        blockedBehaviour: SharedPolicy.BlockedBehaviour? = null,
        showSystemApps: Boolean? = null,
        alwaysOnApps: Set<String>? = null,
        appSettings: Map<String, AppSettings>? = null,
        dailyResetTime: String? = null,
        restrictions: Restrictions? = null,
        rules: List<Rule>? = null,
    ) = SharedPolicy(
        version = 1, mode = mode, apps = apps, blockedBehaviour = blockedBehaviour, showSystemApps = showSystemApps,
        alwaysOnApps = alwaysOnApps, appSettings = appSettings, dailyResetTime = dailyResetTime,
        restrictions = restrictions, rules = rules,
    )

    private fun user(
        whitelist: Set<String>? = null,
        blacklist: Set<String>? = null,
        showSystemApps: Boolean? = null,
        alwaysOnApps: Set<String>? = null,
        appSettings: Map<String, AppSettings>? = null,
        restrictions: Restrictions? = null,
        rules: List<Rule>? = null,
    ) = UserPolicy(
        version = 1, whitelist = whitelist, blacklist = blacklist, showSystemApps = showSystemApps,
        alwaysOnApps = alwaysOnApps, appSettings = appSettings, restrictions = restrictions, rules = rules,
    )

    private fun rule(id: String, params: JsonObject = JsonObject(emptyMap()), enabled: Boolean? = null) =
        Rule(id = id, type = "daily_limit", params = params, enabled = enabled)

    @Test fun appliesDefaultsWhenNothingIsSet() {
        val e = mergePolicy(shared(), user())
        assertEquals(SharedPolicy.Mode.WHITELIST, e.mode)
        assertEquals(emptySet<String>(), e.apps)
        assertEquals(SharedPolicy.BlockedBehaviour.HIDDEN, e.blockedBehaviour)
        assertFalse(e.showSystemApps)
        assertEquals("04:00", e.dailyResetTime)
        assertTrue(e.playStoreWhileDocked)
        assertEquals(emptyList<Rule>(), e.rules)
        assertEquals(EffectiveRestrictions(), e.restrictions)
    }

    @Test fun userScalarsWinIncludingFalse() {
        val e = mergePolicy(shared(showSystemApps = true, dailyResetTime = "05:00"), user(showSystemApps = false))
        assertFalse(e.showSystemApps)
        assertEquals("05:00", e.dailyResetTime)
    }

    @Test fun alwaysOnAppsReplacedWholesaleEvenWithEmptySet() {
        assertEquals(emptySet<String>(), mergePolicy(shared(alwaysOnApps = setOf("a")), user(alwaysOnApps = emptySet())).alwaysOnApps)
        assertEquals(setOf("a"), mergePolicy(shared(alwaysOnApps = setOf("a")), user()).alwaysOnApps)
    }

    @Test fun mergesAppSettingsPerAppAndRestrictionsKeyByKey() {
        val e = mergePolicy(
            shared(
                appSettings = mapOf("a" to AppSettings(listOf(15)), "b" to AppSettings(listOf(5))),
                restrictions = Restrictions(blockSafeMode = false),
            ),
            user(appSettings = mapOf("a" to AppSettings(listOf(30))), restrictions = Restrictions(blockVpnChanges = false)),
        )
        assertEquals(mapOf("a" to AppSettings(listOf(30)), "b" to AppSettings(listOf(5))), e.appSettings)
        assertFalse(e.restrictions.blockSafeMode)
        assertFalse(e.restrictions.blockVpnChanges)
        assertTrue(e.restrictions.blockFactoryReset)
    }

    @Test fun blocksInstallsByDefaultAndLetsAUserOverrideIt() {
        assertTrue(mergePolicy(shared(), user()).restrictions.blockInstalls)
        assertFalse(mergePolicy(shared(restrictions = Restrictions(blockInstalls = false)), user()).restrictions.blockInstalls)
        assertTrue(mergePolicy(shared(restrictions = Restrictions(blockInstalls = false)), user(restrictions = Restrictions(blockInstalls = true))).restrictions.blockInstalls)
        // Block user switching is on by default, and a User value wins over the shared one.
        assertTrue(mergePolicy(shared(), user()).restrictions.blockUserSwitching)
        assertFalse(mergePolicy(shared(restrictions = Restrictions(blockUserSwitching = false)), user()).restrictions.blockUserSwitching)
        assertTrue(mergePolicy(shared(restrictions = Restrictions(blockUserSwitching = false)), user(restrictions = Restrictions(blockUserSwitching = true))).restrictions.blockUserSwitching)
    }

    @Test fun mergesRulesByIdDropsDisabledKeepsSharedOrderThenUserOnly() {
        val minutes1 = buildJsonObject { put("minutes", 1) }
        val e = mergePolicy(
            shared(rules = listOf(rule("a"), rule("b"), rule("c"))),
            user(rules = listOf(rule("b", minutes1), rule("c", enabled = false), rule("d"))),
        )
        assertEquals(listOf("a", "b", "d"), e.rules.map { it.id })
        assertEquals(minutes1, e.rules[1].params)
    }

    @Test fun modeAppsAndBlockedBehaviourComeFromSharedOnly() {
        val e = mergePolicy(
            shared(mode = SharedPolicy.Mode.BLACKLIST, apps = setOf("x"), blockedBehaviour = SharedPolicy.BlockedBehaviour.GREYED),
            user(),
        )
        assertEquals(SharedPolicy.Mode.BLACKLIST, e.mode)
        assertEquals(setOf("x"), e.apps)
        assertEquals(SharedPolicy.BlockedBehaviour.GREYED, e.blockedBehaviour)
    }

    @Test fun appAccessMatchesTheMergeMdExample() {
        val e = mergePolicy(
            shared(mode = SharedPolicy.Mode.BLACKLIST, apps = setOf("chrome", "youtube")),
            user(whitelist = setOf("youtube"), blacklist = setOf("tiktok")),
        )
        assertEquals(AppAccess.ALLOWED, appAccess(e, "youtube"))
        assertEquals(AppAccess.BLOCKED, appAccess(e, "tiktok"))
        assertEquals(AppAccess.BLOCKED, appAccess(e, "chrome"))
        assertEquals(AppAccess.ALLOWED, appAccess(e, "calculator"))
    }

    @Test fun blacklistWinsOverWhitelistForTheSameApp() {
        assertEquals(AppAccess.BLOCKED, appAccess(mergePolicy(shared(), user(whitelist = setOf("a"), blacklist = setOf("a"))), "a"))
    }

    @Test fun whitelistModeAllowsOnlyListedApps() {
        val e = mergePolicy(shared(mode = SharedPolicy.Mode.WHITELIST, apps = setOf("a")), user())
        assertEquals(AppAccess.ALLOWED, appAccess(e, "a"))
        assertEquals(AppAccess.BLOCKED, appAccess(e, "b"))
    }

    @Test fun alwaysOnAppsDoNotBypassBlocking() {
        assertEquals(AppAccess.BLOCKED, appAccess(mergePolicy(shared(alwaysOnApps = setOf("a")), user()), "a"))
    }

    @Test fun manageableAppsAreLauncherAppsAndSystemAppsOnlyWhenShown() {
        val off = mergePolicy(shared(), user())
        val on = mergePolicy(shared(showSystemApps = true), user())
        assertTrue(isManageable(off, hasLauncherIcon = true, isSystem = true))
        assertFalse(isManageable(off, hasLauncherIcon = false, isSystem = true))
        assertTrue(isManageable(on, hasLauncherIcon = false, isSystem = true))
    }
}
