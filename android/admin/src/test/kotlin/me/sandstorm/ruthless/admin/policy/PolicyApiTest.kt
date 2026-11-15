package me.sandstorm.ruthless.admin.policy

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.device.Overview
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The editor's reading of what the admin API sends. The files in `src/test/resources/policy-api` are real answers of a dev Server
 * (names and the PIN replaced, long lists cut).
 */
class PolicyApiTest {
    private fun text(name: String) = checkNotNull(javaClass.getResource("/policy-api/$name.json")) { "missing $name" }.readText()
    private inline fun <reified T> read(name: String): T = AdminJson.decodeFromString<T>(text(name))

    private val shared = read<SharedPolicy>("shared")
    private val user = read<UserPolicy>("user")
    private val userApps = AdminJson.parseToJsonElement(text("apps-user")).jsonObject["apps"]!!.let { AdminJson.decodeFromJsonElement<List<InstalledApp>>(it) }
    private val allApps = AdminJson.parseToJsonElement(text("apps-all")).jsonObject["apps"]!!.let { AdminJson.decodeFromJsonElement<List<InstalledApp>>(it) }
    private val overview = read<Overview>("overview")

    @Test fun decodesTheSharedPolicyAsTheServerWritesIt() {
        assertEquals(SharedPolicy.Mode.WHITELIST, shared.mode)
        assertEquals("4321", shared.pin)
        assertEquals(false, shared.playStoreEnabled)
        assertEquals(true, shared.restrictions?.blockInstalls)
        assertEquals(60, shared.apps!!.size)
        assertEquals(VolumeCap(60), volumeFromRules(shared.rules!!))
    }

    @Test fun decodesAUsersPolicyAndTheAppLists() {
        assertEquals(setOf("com.acellus.acellus"), user.whitelist)
        assertTrue(userApps.any { it.id == "com.acellus.acellus" && it.launchable })
        assertTrue(allApps.size == 60)
    }

    @Test fun decodesTheOverviewForFeaturesAndDeviceCards() {
        assertEquals(3, overview.users.size)
        assertTrue(overview.users.flatMap { it.devices }.any { "block_installs" in it.features })
    }

    private fun savedShared() = SavedPolicy(Scope.Shared, shared, null, allApps.filter { !isNeverBlocked(it.id) }, emptyList(), overview.users.flatMap { it.devices }.flatMap { it.features }.toSet(), PinState(shared.pin), shared.pin != null)
    private fun savedUser() = SavedPolicy(Scope.User("u"), shared, user, userApps, allApps, overview.users.first().devices.flatMap { it.features }.toSet(), PinState(user.pin, user.pinOff == true), shared.pin != null)

    @Test fun theRealPoliciesOpenWithNoUnsavedChanges() {
        for (s in listOf(savedShared(), savedUser())) {
            val state = PolicyEditorState(s.scope)
            state.apply(Loaded(s, null, null))
            assertFalse("dirty on open: ${s.scope}", state.dirty)
            assertTrue(state.current != null)
        }
    }

    @Test fun savingTheRealSharedPolicyUntouchedKeepsEveryListAndRule() {
        val s = savedShared()
        val body = policyBody(buildDocs(initialDraft(s), s), s.scope)
        assertFalse("version" in body)
        assertEquals(shared.apps, body["apps"]!!.let { AdminJson.decodeFromJsonElement<Set<String>>(it) })
        assertEquals(shared.alwaysOnApps, body["alwaysOnApps"]!!.let { AdminJson.decodeFromJsonElement<Set<String>>(it) })
        assertEquals(shared.knownApps, body["knownApps"]!!.let { AdminJson.decodeFromJsonElement<Set<String>>(it) })
        assertEquals(shared.rules, AdminJson.decodeFromJsonElement<List<me.sandstorm.ruthless.core.model.Rule>>(body["rules"]!!))
    }

    @Test fun theSystemAppsOfTheRealPolicyAreAllAlwaysSoNothingNeedsShowSystemApps() {
        val s = savedShared()
        val docs = buildDocs(initialDraft(s), s)
        assertEquals(shared.showSystemApps, docs.shared.showSystemApps)
        val rows = appRows(s, initialDraft(s), showSystem = false, query = "")
        assertTrue(rows.all { it.launchable })
        assertTrue(appRows(s, initialDraft(s), showSystem = true, query = "").size >= rows.size)
    }

    @Test fun editingARealUserAppWritesTheirLists() {
        val s = savedUser()
        val id = userApps.first { it.launchable && it.id != "com.acellus.acellus" }.id
        val body = policyBody(buildDocs(initialDraft(s).setUser(listOf(id), UserLevel.Allow), s), s.scope)
        assertEquals(setOf("com.acellus.acellus", id), AdminJson.decodeFromJsonElement<Set<String>>(body["whitelist"]!!))
    }

    @Test fun theDockingAnswerDecodes() {
        val d = AdminJson.decodeFromString<DockingReplyForTest>(text("docking"))
        assertEquals(1, d.devices.size)
        assertTrue(d.devices.single().enabled)
    }

    @kotlinx.serialization.Serializable
    private data class DockingReplyForTest(val devices: List<DockingStatus>)

    @Test fun aRefusedBodyIsExplainedWithTheServersOwnWords() {
        val body = """{"error":"invalid_body","issues":[{"code":"too_small","path":["rules",2,"params","days"],"message":"Too small: expected array to have >=1 items"}]}"""
        val e = AdminApiException(400, "invalid_body", body)
        assertEquals("The Server refused it: rules.2.params.days: Too small: expected array to have >=1 items", e.saveMessage())
        assertEquals("Too many tries; wait a while", AdminApiException(429, "x", "").saveMessage())
    }

    @Test fun theBodyOfARealRefusalShapeParses() {
        val o: JsonObject = AdminJson.parseToJsonElement("""{"error":"invalid_body","issues":[]}""").jsonObject
        assertEquals("invalid_body", o["error"]!!.jsonPrimitive.content)
    }
}
