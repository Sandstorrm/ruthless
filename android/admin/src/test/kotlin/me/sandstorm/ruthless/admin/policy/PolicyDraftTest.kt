package me.sandstorm.ruthless.admin.policy

import java.io.File
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.Restrictions
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import me.sandstorm.ruthless.core.model.TimeoutSettings

/**
 * The draft, the unsaved-changes check and what a Save writes: the logic of server/src/app/(panel)/policy-editor.tsx.
 * The bodies a Save would send are also written to `src/test/resources/policy-bodies.json`, which the Server's own test
 * (`server/src/lib/admin-policy-bodies.test.ts`) feeds to its validation, so a body the Server would refuse fails there.
 */
class PolicyDraftTest {
    private val apps = listOf(
        InstalledApp("com.yt", "YouTube", launchable = true, system = false),
        InstalledApp("com.tt", "TikTok", launchable = true, system = false),
        InstalledApp("com.android.gallery", "Gallery", launchable = true, system = true),
        InstalledApp("com.hidden.sys", "com.hidden.sys", launchable = false, system = true),
    )

    private fun limit(app: String, minutes: Int, id: String = "limit:$app", enabled: Boolean? = null) =
        Rule(id, "daily_limit", buildJsonObject { put("app", app); put("minutes", minutes) }, if (enabled == false) false else null)

    private val sharedDoc = SharedPolicy(
        version = 7,
        mode = SharedPolicy.Mode.WHITELIST,
        apps = linkedSetOf("com.yt", "com.hidden.sys"),
        alwaysOnApps = linkedSetOf("com.hidden.sys"),
        knownApps = linkedSetOf("com.tt", "com.yt"),
        pin = "1234",
        rules = listOf(limit("com.yt", 30, "limit:com.yt")),
    )

    private fun shared(doc: SharedPolicy = sharedDoc, pin: PinState = PinState(doc.pin)) =
        SavedPolicy(Scope.Shared, doc, null, apps, emptyList(), emptySet(), pin)

    private fun user(doc: UserPolicy = UserPolicy(version = 3), sharedDoc: SharedPolicy = this.sharedDoc) =
        SavedPolicy(Scope.User("u1"), sharedDoc, doc, apps, apps, setOf("rules_engine", "block_installs"), PinState(doc.pin))

    private fun fresh(s: SavedPolicy) = initialDraft(s, Random(1))

    // ---- unsaved changes ----

    @Test fun anUntouchedDraftIsNotUnsavedForAnyShapeOfSavedPolicy() {
        val shapes = listOf(
            shared(SharedPolicy(version = 1)),
            shared(),
            shared(sharedDoc.copy(mode = SharedPolicy.Mode.BLACKLIST, blockedBehaviour = SharedPolicy.BlockedBehaviour.GREYED, dailyResetTime = "05:30")),
            shared(sharedDoc.copy(newApps = NewApps(NewApps.Access.ALLOWED))),
            user(),
            user(UserPolicy(version = 2, whitelist = linkedSetOf("com.tt"), blacklist = linkedSetOf("com.yt"), alwaysOnApps = linkedSetOf("com.tt"), restrictions = Restrictions(blockInstalls = false), dailyResetTime = "03:00")),
            // The 18r regression: a User whose lists the editor writes differently than they are stored (an own Always entry the shared list does not allow).
            user(UserPolicy(version = 2, alwaysOnApps = linkedSetOf("com.tt"))),
            user(UserPolicy(version = 2, whitelist = linkedSetOf("com.hidden.sys"), alwaysOnApps = linkedSetOf())),
            user(UserPolicy(version = 2, pin = "9876")),
            // An old per-User "Off" is gone: it reads as Default.
            user(UserPolicy(version = 2, pinOff = true)),
        )
        for (s in shapes) {
            val state = PolicyEditorState(s.scope)
            state.apply(Loaded(s, null, null))
            assertFalse("dirty from the start: $s", state.dirty)
        }
    }

    @Test fun anEditMakesItUnsavedAndPuttingItBackClearsIt() {
        val s = shared()
        val state = PolicyEditorState(Scope.Shared).also { it.apply(Loaded(s, null, null)) }
        state.edit { it.copy(mode = SharedPolicy.Mode.BLACKLIST) }
        assertTrue(state.dirty)
        state.edit { it.copy(mode = SharedPolicy.Mode.WHITELIST) }
        assertFalse(state.dirty)
        state.edit { it.setShared(listOf("com.tt"), SharedLevel.Allowed) }
        assertTrue(state.dirty)
        state.discard()
        assertFalse(state.dirty)
        assertEquals(fresh(s), state.draft)
    }

    @Test fun everyKindOfEditCountsAsUnsavedInTheSharedScope() {
        val s = shared()
        val state = PolicyEditorState(Scope.Shared).also { it.apply(Loaded(s, null, null)) }
        val edits: List<(Draft) -> Draft> = listOf(
            { it.copy(blockedBehaviour = SharedPolicy.BlockedBehaviour.GREYED) },
            { it.copy(sharedInstalls = false) },
            { it.copy(sharedReset = "05:00") },
            { it.copy(sharedVolume = VolumeCap(50)) },
            { it.copy(sharedDocking = FIRST_DOCKING) },
            { it.copy(newAccess = NewApps.Access.ALWAYS) },
            { it.copy(newTimers = AppTimers(20)) },
            { it.copy(timers = it.timers + ("com.tt" to AppTimers(10))) },
            { it.copy(sharedSwitching = false) },
            { it.copy(pinDigits = "5678") },
        )
        for (edit in edits) {
            state.discard()
            state.edit(edit)
            assertTrue(state.dirty)
        }
    }

    @Test fun everyKindOfEditCountsAsUnsavedInAUserScope() {
        val s = user()
        val state = PolicyEditorState(s.scope).also { it.apply(Loaded(s, null, null)) }
        val edits: List<(Draft) -> Draft> = listOf(
            { it.setUser(listOf("com.tt"), UserLevel.Allow) },
            { it.copy(userNewLevel = UserNewLevel.Block) },
            { it.copy(userNewTimers = AppTimers()) },
            { it.copy(userInstalls = Tri.Off) },
            { it.copy(userReset = "06:00") },
            { it.copy(userVolume = UserVolume.Off) },
            { it.copy(userDocking = UserDocking.Off) },
            { it.copy(userTimers = it.userTimers + ("com.yt" to UserAppTimers(UserLimit.None))) },
            { it.copy(userSwitching = Tri.Off) },
            { it.copy(pinMode = PinMode.On, pinDigits = "4321") },
        )
        for (edit in edits) {
            state.discard()
            state.edit(edit)
            assertTrue(state.dirty)
        }
    }

    @Test fun aReloadKeepsUnsavedEditsAndOtherwiseFollowsTheSavedPolicy() {
        val s = shared()
        val state = PolicyEditorState(Scope.Shared).also { it.apply(Loaded(s, null, null)) }
        // Nothing edited: a changed saved policy (the Server decided on a new app) shows without the Save bar.
        val newer = shared(sharedDoc.copy(version = 8, apps = linkedSetOf("com.yt", "com.hidden.sys", "com.tt"), knownApps = linkedSetOf("com.tt", "com.yt", "zz")))
        state.apply(Loaded(newer, null, null))
        assertFalse(state.dirty)
        assertTrue("com.tt" in state.draft!!.listed)
        // With an edit in progress, a reload keeps the draft and the bar stays true.
        state.edit { it.copy(sharedReset = "07:00") }
        state.apply(Loaded(shared(sharedDoc.copy(version = 9)), null, null))
        assertTrue(state.dirty)
        assertEquals("07:00", state.draft!!.sharedReset)
    }

    // ---- what a Save writes ----

    @Test fun savingAnUntouchedSharedPolicyChangesNothingButTheNormalisingTheEditorAlwaysDoes() {
        val s = shared()
        val body = policyBody(buildDocs(fresh(s), s), s.scope)
        assertFalse("version" in body)
        assertEquals(JsonPrimitive("1234"), body["pin"])
        assertEquals(JsonArray(listOf(JsonPrimitive("com.yt"), JsonPrimitive("com.hidden.sys"))), body["apps"])
        // Block installs and Block user switching are written explicitly.
        assertEquals(buildJsonObject { put("blockInstalls", true); put("blockUserSwitching", true) }, body["restrictions"])
        // `knownApps` and the rules the editor does not own survive.
        assertEquals(JsonArray(listOf(JsonPrimitive("com.tt"), JsonPrimitive("com.yt"))), body["knownApps"])
    }

    @Test fun aUsersBodyHoldsOnlyTheirChoices() {
        val s = user()
        val d = fresh(s)
        assertEquals(emptyMap<String, UserLevel>(), d.levels)
        val body = policyBody(buildDocs(d, s), s.scope)
        assertEquals(setOf("whitelist", "blacklist"), body.keys)
        val edited = policyBody(buildDocs(d.setUser(listOf("com.tt"), UserLevel.Always).setUser(listOf("com.yt"), UserLevel.Block).copy(userInstalls = Tri.Off, userReset = "06:00"), s), s.scope)
        assertEquals(JsonArray(listOf(JsonPrimitive("com.tt"))), edited["whitelist"])
        assertEquals(JsonArray(listOf(JsonPrimitive("com.yt"))), edited["blacklist"])
        // An Always choice the shared list does not have gives the User an always-on list of their own, with the shared entries kept.
        assertEquals(JsonArray(listOf(JsonPrimitive("com.hidden.sys"), JsonPrimitive("com.tt"))), edited["alwaysOnApps"])
        assertEquals(buildJsonObject { put("blockInstalls", false) }, edited["restrictions"])
        assertEquals(JsonPrimitive("06:00"), edited["dailyResetTime"])
    }

    @Test fun matchingTheSharedPolicyClearsAUsersOwnValues() {
        val s = user(UserPolicy(version = 2, restrictions = Restrictions(blockInstalls = false), dailyResetTime = "03:00"))
        val d = fresh(s).copy(userInstalls = Tri.Inherit, userReset = null)
        val body = policyBody(buildDocs(d, s), s.scope)
        assertFalse("restrictions" in body || "dailyResetTime" in body)
    }

    @Test fun timersVolumeAndDockingGoIntoRulesAndTheOtherRulesSurvive() {
        val keep = Rule("custom", "future_type", buildJsonObject { put("x", 1) })
        val s = shared(sharedDoc.copy(rules = listOf(keep, limit("com.yt", 30))))
        val d = fresh(s).copy(
            timers = fresh(s).timers + ("com.tt" to AppTimers(15, listOf(TimeWindow("window:com.tt:abc", WindowMode.Block, listOf(7, 6), "09:00", "12:00")))),
            sharedVolume = VolumeCap(55, 30),
            sharedDocking = DockingConfig("21:30", 15, PenaltyChoice.RestrictedDay),
        )
        val rules = buildDocs(d, s).shared.rules!!
        assertEquals(listOf("custom", "limit:com.tt", "window:com.tt:abc", "limit:com.yt", "volume", "docking").sorted(), rules.map { it.id }.sorted())
        assertEquals(keep, rules.first())
        assertEquals(Docs::class, buildDocs(d, s)::class)
        assertEquals(VolumeCap(55, 30), volumeFromRules(rules))
        assertEquals(DockingConfig("21:30", 15, PenaltyChoice.RestrictedDay), dockingFromRules(rules))
        assertEquals(listOf(7, 6).sorted(), timersFromRules(rules)["com.tt"]!!.windows.single().days)
    }

    @Test fun newAppsIsOmittedWhileBlockedWithNoTimerAndWrittenOtherwise() {
        assertNull(newAppsDoc(NewApps.Access.BLOCKED, AppTimers()))
        assertEquals(NewApps(access = NewApps.Access.ALLOWED), newAppsDoc(NewApps.Access.ALLOWED, AppTimers()))
        val timer = newAppsDoc(NewApps.Access.BLOCKED, AppTimers(20, listOf(TimeWindow("w", WindowMode.Allow, listOf(3, 1), "15:00", "18:00"))))!!.timer!!
        assertEquals(20, timer.limitMinutes)
        assertEquals(listOf(1, 3), timer.windows!!.single().days)
    }

    @Test fun aUsersCustomEmptyTimerIsStoredAsEmptyNotAsFollowingTheSharedOne() {
        assertNull(userNewAppsDoc(UserNewLevel.Default, null))
        val doc = userNewAppsDoc(UserNewLevel.Default, AppTimers())!!
        assertNull(doc.access)
        assertEquals(me.sandstorm.ruthless.core.model.NewAppsTimer(), doc.timer)
        assertEquals(NewApps.Access.ALWAYS, userNewAppsDoc(UserNewLevel.Always, null)!!.access)
    }

    // ---- System apps ----

    private val hidden = "com.hidden.sys"

    @Test fun systemAppsStayOffWhileEveryAppWithNoIconIsAlways() {
        val s = shared()
        assertNull(buildDocs(fresh(s), s).shared.showSystemApps)
    }

    @Test fun givingAnAppWithNoIconAnotherLevelTurnsShowSystemAppsOnForTheShared() {
        val s = shared()
        val d = fresh(s).setShared(listOf(hidden), SharedLevel.Allowed)
        assertEquals(true, buildDocs(d, s).shared.showSystemApps)
    }

    @Test fun forAUserMatchingTheSharedValueClearsTheirOwn() {
        val s = user(UserPolicy(version = 2, showSystemApps = true))
        val d = fresh(s)
        // Back to the shared value (off) while it is no longer needed: a stray true is not kept once the user's levels change it.
        val changed = d.setUser(listOf(hidden), UserLevel.Block)
        assertEquals(true, buildDocs(changed, s).user.showSystemApps)
        val saved = buildDocs(d, s)
        assertEquals(true, saved.user.showSystemApps)
    }

    // ---- the app list ----

    @Test fun rowsFollowTheSystemAppsFilterAndTheSearchAndNameUnlistedIds() {
        val s = shared(sharedDoc.copy(alwaysOnApps = linkedSetOf(hidden, "api35")))
        val d = fresh(s)
        assertEquals(listOf("com.yt", "com.tt", "com.android.gallery"), appRows(s, d, showSystem = false, query = "").map { it.id })
        val withSystem = appRows(s, d, showSystem = true, query = "").map { it.id }
        assertTrue(hidden in withSystem && "api35" in withSystem)
        assertEquals(listOf("com.yt"), appRows(s, d, showSystem = false, query = " yout ").map { it.id })
        assertEquals(listOf("api35"), appRows(s, d, showSystem = true, query = "api").map { it.id })
        assertTrue(appRows(s, d, true, "").single { it.id == "api35" }.unknown)
    }

    @Test fun neverBlockedIdsGetNoRow() {
        val s = shared(sharedDoc.copy(alwaysOnApps = linkedSetOf("android", "me.sandstorm.ruthless.guard", hidden)))
        assertFalse(appRows(s, fresh(s), true, "").any { it.id == "android" || it.id.endsWith(".guard") })
    }

    @Test fun theBulkLevelIsLitOnlyWhenEveryShownAppSharesIt() {
        assertEquals(SharedLevel.Blocked, commonLevel(listOf(SharedLevel.Blocked, SharedLevel.Blocked)))
        assertNull(commonLevel(listOf(SharedLevel.Blocked, SharedLevel.Allowed)))
        assertNull(commonLevel(emptyList<SharedLevel>()))
    }

    @Test fun bulkTimersReplaceTheShownAppsOnlyAndGiveEachWindowAnIdOfItsOwn() {
        val s = shared()
        val template = AppTimers(20, listOf(TimeWindow("tmpl", WindowMode.Allow, listOf(1), "10:00", "11:00")))
        val d = fresh(s).bulkTimers(listOf("com.tt", "com.android.gallery"), template, Random(2))
        assertEquals(setOf("com.yt", "com.tt", "com.android.gallery"), d.timers.keys)
        assertTrue(d.timers.getValue("com.tt").windows.single().id.startsWith("window:com.tt:"))
        assertTrue(d.timers.getValue("com.tt").windows.single().id != d.timers.getValue("com.android.gallery").windows.single().id)
        // An empty template clears them.
        val cleared = d.bulkTimers(listOf("com.tt"), AppTimers())
        assertFalse("com.tt" in cleared.timers)
        assertTrue("com.yt" in cleared.timers)
    }

    @Test fun bulkUserTimersWithNothingSetClearsAndOtherwiseReplaces() {
        val s = user()
        val d = fresh(s).bulkUserTimers(listOf("com.tt"), UserAppTimers(UserLimit.Set(5)))
        assertEquals(UserLimit.Set(5), d.userTimers["com.tt"]!!.limit)
        assertFalse("com.tt" in d.bulkUserTimers(listOf("com.tt"), UserAppTimers()).userTimers)
    }

    @Test fun bulkAndSingleLevelsWriteTheRightLists() {
        val s = shared()
        val d = fresh(s).setShared(listOf("com.tt", "com.android.gallery"), SharedLevel.Always)
        assertEquals(setOf("com.yt", hidden, "com.tt", "com.android.gallery"), d.listed.toSet())
        assertEquals(setOf(hidden, "com.tt", "com.android.gallery"), d.sharedAlwaysOn.toSet())
        val u = fresh(user()).setUser(listOf("com.tt", "com.yt"), UserLevel.Block)
        assertEquals(UserLevel.Block, u.levels["com.tt"])
        assertEquals(emptyMap<String, UserLevel>(), u.setUser(listOf("com.tt", "com.yt"), UserLevel.Default).levels)
    }

    // ---- checks before a Save ----

    @Test fun aTimeWindowWithNoDayIsRefusedBeforeTheServerWould() {
        val s = shared()
        val d = fresh(s).copy(timers = mapOf("com.tt" to AppTimers(null, listOf(TimeWindow("w", WindowMode.Allow, emptyList(), "10:00", "11:00")))))
        val p = problems(d) { if (it == "com.tt") "TikTok" else it }
        assertEquals(1, p.size)
        assertTrue(p.single().startsWith("TikTok"))
        assertTrue(problems(fresh(s)) { it }.isEmpty())
    }

    @Test fun aUsersSwitchesAreWrittenOnlyWhenSetAndOwnPinsStartFromSixDigits() {
        val s = user()
        val body = policyBody(buildDocs(fresh(s).copy(userSwitching = Tri.Off), s), s.scope)
        assertEquals(buildJsonObject { put("blockUserSwitching", false) }, body["restrictions"])
        repeat(50) { assertTrue(Regex("\\d{6}").matches(randomPin(java.util.Random(it.toLong())))) }
    }

    @Test fun pinsAreFourToEightDigits() {
        assertTrue(validPin("1234") && validPin("12345678"))
        assertFalse(validPin("123") || validPin("123456789") || validPin("12a4") || validPin(""))
    }

    @Test fun pinChoicesMapToTheirEndpoints() {
        assertEquals(PinCall.Clear, pinCall(fresh(shared()).copy(pinMode = PinMode.Default)))
        assertEquals(PinCall.Set("4321"), pinCall(fresh(user()).copy(pinMode = PinMode.On, pinDigits = "4321")))
        assertEquals("/api/admin/policy/shared/pin", pinPath(Scope.Shared))
        assertEquals("/api/admin/policy/users/u1/pin", pinPath(Scope.User("u1")))
        assertEquals("/api/admin/policy/users/u1", policyPath(Scope.User("u1")))
    }

    @Test fun theSavedPinOfAUserShowsAsOwnAndWithoutOneAsDefault() {
        assertEquals(PinMode.On, fresh(user(UserPolicy(version = 1, pin = "4444"))).pinMode)
        assertEquals(PinMode.Default, fresh(user(UserPolicy(version = 1, pinOff = true))).pinMode)
        assertEquals(PinMode.Default, fresh(user()).pinMode)
        assertEquals(PinMode.On, fresh(shared()).pinMode)
    }

    @Test fun anEditedPinCountsAsUnsavedOnItsOwn() {
        val s = shared()
        assertFalse(pinChanged(fresh(s), s))
        assertTrue(pinChanged(fresh(s).copy(pinDigits = "0000"), s))
        assertTrue(pinChanged(fresh(s).copy(pinMode = PinMode.Default), s))
        // Digits typed while the PIN is not On do not count.
        assertFalse(pinChanged(fresh(user()).copy(pinDigits = "1234"), user()))
    }

    // ---- bodies the Server accepts ----

    private fun bodies(): JsonObject {
        val keep = Rule("custom", "future_type", buildJsonObject { put("x", 1) })
        val full = shared(sharedDoc.copy(rules = listOf(keep, limit("com.yt", 30)), newApps = NewApps(NewApps.Access.ALLOWED), restrictions = Restrictions(blockSafeMode = false)))
        val fullDraft = fresh(full).copy(
            blockedBehaviour = SharedPolicy.BlockedBehaviour.GREYED,
            sharedReset = "05:15",
            newAccess = NewApps.Access.ALWAYS,
            newTimers = AppTimers(20, listOf(TimeWindow("w", WindowMode.Block, listOf(6, 7), "09:00", "10:30"))),
            timers = mapOf("com.yt" to AppTimers(45, listOf(TimeWindow("window:com.yt:a1b2c3", WindowMode.Allow, listOf(1, 2, 3, 4, 5), "15:00", "18:00"))), "com.tt" to AppTimers(0)),
            sharedVolume = VolumeCap(70, 40),
            sharedDocking = DockingConfig("21:00", 30, PenaltyChoice.SubtractTime(25)),
        ).setShared(listOf("com.tt"), SharedLevel.Always).setShared(listOf("com.yt"), SharedLevel.Blocked)
        val none = shared(SharedPolicy(version = 1))
        val sharedRules = listOf(limit("com.yt", 30, "s-limit"), Rule("dock", "docking", buildJsonObject {
            put("deadline", "21:00"); put("penalty", buildJsonObject { put("type", "none") })
        }), Rule("volume", "volume_cap", buildJsonObject { put("maxPercent", 60) }))
        val us = user(UserPolicy(version = 4, pin = "2468"), sharedDoc.copy(rules = sharedRules))
        val userDraft = fresh(us).setUser(listOf("com.tt"), UserLevel.Always).setUser(listOf("com.yt"), UserLevel.Block).setUser(listOf("com.hidden.sys"), UserLevel.Allow).copy(
            userInstalls = Tri.Off, userReset = "03:30",
            userNewLevel = UserNewLevel.Allow, userNewTimers = AppTimers(10, listOf(TimeWindow("w", WindowMode.Allow, listOf(1), "08:00", "09:00"))),
            userTimers = mapOf("com.yt" to UserAppTimers(UserLimit.Set(15), listOf(), listOf(TimeWindow("window:com.yt:zz", WindowMode.Block, listOf(7), "10:00", "11:00"))), "com.tt" to UserAppTimers(UserLimit.None)),
            userVolume = UserVolume.Set(VolumeCap(30, 10)),
            userDocking = UserDocking.Set(DockingConfig("20:00", 0, PenaltyChoice.RestrictedDay)),
        )
        val userOff = fresh(us).copy(userVolume = UserVolume.Off, userDocking = UserDocking.Off, userNewTimers = AppTimers())
        return buildJsonObject {
            put("shared-untouched", entry(shared(), fresh(shared())))
            put("shared-empty", entry(none, fresh(none)))
            put("shared-edited", entry(full, fullDraft))
            put("user-untouched", entry(us, fresh(us)))
            put("user-edited", entry(us, userDraft))
            put("user-off", entry(us, userOff))
        }
    }

    private fun entry(s: SavedPolicy, d: Draft) = buildJsonObject {
        put("scope", if (s.isShared) "shared" else "user")
        put("body", policyBody(buildDocs(d, s), s.scope))
    }

    @Test fun theBodiesASaveSendsAreTheOnesTheServersValidationAccepts() {
        val file = File("src/test/resources/policy-bodies.json")
        val actual = bodies()
        if (System.getenv("UPDATE_POLICY_GOLDEN") == "1") {
            file.parentFile.mkdirs()
            file.writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), actual) + "\n")
        }
        assertTrue("run once with UPDATE_POLICY_GOLDEN=1 to write ${file.path}", file.exists())
        assertEquals(Json.parseToJsonElement(file.readText()).jsonObject, actual)
    }

    @Test
    fun `recently installed shows every app, newest first, those without a date last`() {
        val rows = listOf(
            AppRow("a", "A", launchable = true, system = false, installedAt = 1_000),
            AppRow("b", "B", launchable = true, system = true),
            AppRow("c", "C", launchable = true, system = false, installedAt = 3_000),
            AppRow("d", "D", launchable = true, system = true),
        )
        assertEquals(listOf("c", "a", "b", "d"), appsShown(rows, Show.Recent) { SharedLevel.Blocked }.map { it.id })
        assertEquals(listOf("a", "b", "c", "d"), appsShown(rows, Show.All) { SharedLevel.Blocked }.map { it.id })
    }

    @Test
    fun `timeout settings are stored only as far as they are set`() {
        val s = shared()
        val d = fresh(s).copy(sharedTimeout = TimeoutSettings(warnMinutes = 5, message = ""))
        assertEquals(TimeoutSettings(warnMinutes = 5), buildDocs(d, s).shared.timeout)
        assertTrue(policyChanged(d, s))
        assertFalse(policyChanged(d.copy(sharedTimeout = TimeoutSettings(message = "")), s))
        val u = user(sharedDoc = sharedDoc.copy(timeout = TimeoutSettings(allow = TimeoutSettings.Allow.PHONE)))
        assertFalse(policyChanged(fresh(u), u))
        assertEquals(TimeoutSettings.Allow.PHONE, buildDocs(fresh(u), u).effective.timeout.allow)
    }
}
