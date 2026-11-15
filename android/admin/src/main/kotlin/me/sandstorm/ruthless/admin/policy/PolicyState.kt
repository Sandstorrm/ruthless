package me.sandstorm.ruthless.admin.policy

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.admin.device.DeviceCard
import me.sandstorm.ruthless.admin.device.Overview
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminClient
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.readable
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.Penalty
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy

// ---- what the Server sends ---------------------------------------------------------------------------------------------

@Serializable
private data class AppsReply(val apps: List<InstalledApp> = emptyList())

/** One check of the docking rule: [result] is `docked`, `missed` or `not_checked`. Times are epoch ms. */
@Serializable
data class DockingCheck(val ruleId: String, val deadlineAt: Long, val result: String, val checkedAt: Long = 0)

/** Where a device stands with the docking rule (`GET /api/admin/users/:id/docking`). */
@Serializable
data class DockingStatus(
    val deviceId: String,
    val enabled: Boolean = true,
    val dockedSince: Long? = null,
    /** Newest first. */
    val checks: List<DockingCheck> = emptyList(),
    val penalties: List<Penalty> = emptyList(),
)

@Serializable
private data class DockingReply(val devices: List<DockingStatus?> = emptyList())

/** A User's devices and where each stands with the docking rule. */
data class DockingInfo(val devices: List<DeviceCard>, val statuses: Map<String, DockingStatus>)

/** What one load brings: the saved policy, and for a User the name and the docking state of their devices. */
data class Loaded(val saved: SavedPolicy, val userName: String?, val docking: DockingInfo?)

/** Reads everything the editor shows. The shared page needs every device's features, a User's page their own. */
suspend fun AdminClient.loadPolicy(scope: Scope): Loaded = coroutineScope {
    val shared = async { getAs<SharedPolicy>("/api/admin/policy/shared") }
    val overview = async { getAs<Overview>("/api/admin/overview") }
    when (scope) {
        is Scope.Shared -> {
            val apps = async { getAs<AppsReply>("/api/admin/apps").apps }
            val sh = shared.await()
            val features = overview.await().users.flatMap { it.devices }.flatMap { it.features }.toSet()
            Loaded(SavedPolicy(scope, sh, null, apps.await().filter { !isNeverBlocked(it.id) }, emptyList(), features, PinState(sh.pin), sh.pin != null), null, null)
        }
        is Scope.User -> {
            val user = async { getAs<UserPolicy>("/api/admin/policy/users/${scope.id}") }
            val apps = async { getAs<AppsReply>("/api/admin/apps", mapOf("userId" to scope.id)).apps }
            val allApps = async { getAs<AppsReply>("/api/admin/apps").apps }
            val docking = async { getAs<DockingReply>("/api/admin/users/${scope.id}/docking").devices.filterNotNull() }
            val sh = shared.await()
            val u = user.await()
            val card = overview.await().users.firstOrNull { it.id == scope.id }
            val devices = card?.devices ?: emptyList()
            Loaded(
                SavedPolicy(scope, sh, u, apps.await().filter { !isNeverBlocked(it.id) }, allApps.await().filter { !isNeverBlocked(it.id) }, devices.flatMap { it.features }.toSet(), PinState(u.pin, u.pinOff == true), sh.pin != null),
                card?.name,
                DockingInfo(devices, docking.await().associateBy { it.deviceId }),
            )
        }
    }
}

/** The reason the Server gave for refusing a body: the first issue, as "path: message". */
fun Throwable.saveMessage(): String {
    if (this is AdminApiException && error == "invalid_body") {
        val issue = runCatching { AdminJson.parseToJsonElement(body).jsonObject["issues"]!!.jsonArray.first().jsonObject }.getOrNull()
        val message = issue?.get("message")?.jsonPrimitive?.content
        val path = issue?.get("path")?.jsonArray?.joinToString(".") { it.jsonPrimitive.content }
        if (message != null) return "The Server refused it: ${if (path.isNullOrEmpty()) message else "$path: $message"}"
    }
    return readable()
}

// ---- the state ---------------------------------------------------------------------------------------------------------

enum class SaveStatus { Idle, Saving, Saved, Error }

/**
 * The editor of one scope (the shared policy, or one User): the saved policy as last read, the draft being edited, and the
 * view state of the app list. It is a plain holder of Compose state rather than something remembered inside a screen, so a
 * draft survives the list scrolling its items away, a tab switch and a reload. A reload while there are unsaved edits keeps
 * them (the Save bar is then true); with none, the draft follows the saved policy, as the panel's editor does.
 */
class PolicyEditorState(val scope: Scope) {
    var loaded by mutableStateOf<Loaded?>(null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var draft by mutableStateOf<Draft?>(null)
        private set
    var status by mutableStateOf(SaveStatus.Idle)
        private set
    var saveError by mutableStateOf<String?>(null)
        private set
    /** Save was tried with a PIN that is not 4 to 8 digits. */
    var pinTried by mutableStateOf(false)
        private set

    // The view of the app list. None of it is saved with the policy.
    var query by mutableStateOf("")
    var show by mutableStateOf(Show.All)
    var showSystem by mutableStateOf(false)
    var showPackages by mutableStateOf(false)

    // The timers dialogs. Their edits go into the draft; which one is open, and the bulk template, are only view state.
    var timersApp by mutableStateOf<String?>(null)
    var newTimersOpen by mutableStateOf(false)
    var bulkOpen by mutableStateOf(false)
    var bulkShared by mutableStateOf(AppTimers())
    var bulkUser by mutableStateOf(UserAppTimers())

    val saved: SavedPolicy? get() = loaded?.saved

    private var owner: String? = null

    /** A different sign-in (another Server, or after signing out) starts from nothing: another Server's draft must not show. */
    fun adopt(session: String) {
        if (owner != null && owner != session) {
            loaded = null
            draft = null
            loadError = null
            status = SaveStatus.Idle
            saveError = null
            pinTried = false
            timersApp = null
            newTimersOpen = false
            bulkOpen = false
        }
        owner = session
    }

    /** What a Save writes for the draft, and what the saved policy would write untouched. */
    private val docs by derivedStateOf { saved?.let { s -> draft?.let { buildDocs(it, s) } } }
    private val savedDocs by derivedStateOf { saved?.let { buildDocs(initialDraft(it), it) } }

    /** The draft's documents and the merged policy they make, for the screen. */
    val current: Docs? get() = docs

    val policyDirty: Boolean get() { val s = saved ?: return false; val d = docs ?: return false; return d.of(s.scope) != savedDocs?.of(s.scope) }
    val pinDirty: Boolean get() { val s = saved ?: return false; val d = draft ?: return false; return pinChanged(d, s) }
    /** Unsaved means the draft differs from what is saved, so putting a change back removes the Save bar. */
    val dirty: Boolean get() = (policyDirty || pinDirty) && status != SaveStatus.Saved

    /** Applies an edit to the draft. */
    fun edit(change: (Draft) -> Draft) {
        val d = draft ?: return
        draft = change(d)
        if (status != SaveStatus.Saving) status = SaveStatus.Idle
        saveError = null
    }

    fun editPin(digits: String) {
        edit { it.copy(pinDigits = digits) }
        pinTried = false
    }

    fun discard() {
        val s = saved ?: return
        draft = initialDraft(s)
        showSystem = SharedLevelHelper.showSystemOf(s)
        pinTried = false
        saveError = null
        status = SaveStatus.Idle
    }

    /** Takes a fresh read. Unsaved edits are kept; with none, the draft follows the saved policy. */
    fun apply(fresh: Loaded) {
        val old = loaded
        val wasDirty = dirty
        loaded = fresh
        loadError = null
        if (old == null) {
            draft = initialDraft(fresh.saved)
            showSystem = SharedLevelHelper.showSystemOf(fresh.saved)
        } else if (old.saved.signature != fresh.saved.signature && !wasDirty) {
            discard()
        }
    }

    suspend fun refresh(client: AdminClient) {
        try {
            apply(client.loadPolicy(scope))
        } catch (e: IOException) {
            if (loaded == null) loadError = e.readable()
        }
    }

    /**
     * Writes the draft: the policy first (its document still holds the old PIN, which the PIN call then replaces), then the PIN
     * through its own endpoints. Returns null when it was saved, else what to tell the owner.
     */
    suspend fun save(client: AdminClient, labelOf: (String) -> String): SaveOutcome {
        val s = saved ?: return SaveOutcome.Refused("Nothing loaded yet")
        val d = draft ?: return SaveOutcome.Refused("Nothing loaded yet")
        if (d.pinMode == PinMode.On && !validPin(d.pinDigits)) {
            pinTried = true
            return SaveOutcome.Refused("A PIN is 4 to 8 digits.")
        }
        pinTried = false
        problems(d, labelOf).firstOrNull()?.let { return SaveOutcome.Refused(it) }
        status = SaveStatus.Saving
        saveError = null
        try {
            if (policyDirty) client.put(policyPath(s.scope), policyBody(docs!!, s.scope))
            if (pinDirty) {
                when (val call = pinCall(d)) {
                    PinCall.Clear -> client.delete(pinPath(s.scope))
                    PinCall.SwitchOff -> client.put(pinPath(s.scope), buildJsonObject { put("off", true) })
                    is PinCall.Set -> client.put(pinPath(s.scope), buildJsonObject { put("pin", call.pin) })
                }
            }
        } catch (e: IOException) {
            status = SaveStatus.Error
            saveError = e.saveMessage()
            return SaveOutcome.Failed(saveError!!)
        }
        status = SaveStatus.Saved
        return SaveOutcome.Saved
    }

    fun clearError() {
        if (status == SaveStatus.Error) status = SaveStatus.Idle
    }
}

sealed interface SaveOutcome {
    data object Saved : SaveOutcome
    data class Refused(val message: String) : SaveOutcome
    data class Failed(val message: String) : SaveOutcome
}

private object SharedLevelHelper {
    /** The System apps switch only says which rows to show; it starts as the merged `showSystemApps`. */
    fun showSystemOf(s: SavedPolicy): Boolean = me.sandstorm.ruthless.core.policy.mergePolicy(s.shared, s.initialUser).showSystemApps
}

/** One editor per scope, kept for the life of the app so a draft outlives the list items (and the screens) that show it. */
object PolicyEditors {
    private val editors = HashMap<Scope, PolicyEditorState>()

    fun of(scope: Scope): PolicyEditorState = synchronized(editors) { editors.getOrPut(scope) { PolicyEditorState(scope) } }
}
