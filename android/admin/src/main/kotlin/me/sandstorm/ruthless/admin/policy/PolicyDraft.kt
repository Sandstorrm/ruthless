package me.sandstorm.ruthless.admin.policy

import kotlin.random.Random
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.NewAppsTimer
import me.sandstorm.ruthless.core.model.NewAppsTimerWindowsInner
import me.sandstorm.ruthless.core.model.Restrictions
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import me.sandstorm.ruthless.core.policy.AppAccess
import me.sandstorm.ruthless.core.policy.EffectivePolicy
import me.sandstorm.ruthless.core.policy.appAccess
import me.sandstorm.ruthless.core.policy.mergePolicy
import me.sandstorm.ruthless.core.model.TimeoutSettings

// The editor's draft: what is on screen, as plain values, and the maths that turns it into policy documents, tells whether it
// differs from what is saved, and checks it before a Save. A port of the logic in server/src/app/(panel)/policy-editor.tsx;
// kept free of Compose so it can be unit tested. The panel's behaviour is the spec.

/** A choice a User can leave at Default: Inherit follows the shared policy, On and Off replace it. */
enum class Tri { Inherit, On, Off }

private fun Boolean?.tri() = when (this) { null -> Tri.Inherit; true -> Tri.On; false -> Tri.Off }
private fun Tri.value(): Boolean? = when (this) { Tri.Inherit -> null; Tri.On -> true; Tri.Off -> false }

/**
 * What the Offline PIN row is set to. Default is no PIN of its own: a User follows the shared PIN. The shared policy is always
 * On: the PIN is not optional.
 */
enum class PinMode { Default, On }

fun validPin(digits: String) = Regex("^\\d{4,8}$").matches(digits)

/** Six random digits, like the Server makes when no PIN is set: what Own PIN starts from. */
fun randomPin(random: java.util.Random = java.security.SecureRandom()): String = random.nextInt(1_000_000).toString().padStart(6, '0')

/** A User's own choice for new apps. */
enum class UserNewLevel(val label: String) { Default("Default"), Allow("Allow"), Block("Block"), Always("Always") }

sealed interface Scope {
    data object Shared : Scope
    data class User(val id: String) : Scope
}

/** The saved offline PIN of this scope (the plain digits, as the admin API returns them); a User without one follows the shared PIN. */
data class PinState(val value: String? = null)

/** Everything the editor reads from the Server: the saved policy documents, the apps, and what the devices can do. */
data class SavedPolicy(
    val scope: Scope,
    val shared: SharedPolicy,
    /** The User's own policy; null in the shared scope. */
    val user: UserPolicy?,
    /** The apps the policy can set a level or timer for (the User's own devices in a User's scope, every device in the shared one). */
    val apps: List<InstalledApp>,
    /** For a User: the apps of every device, to tell what an id the policy names really is. */
    val allApps: List<InstalledApp>,
    val features: Set<String>,
    val pin: PinState,
    /** Devices a daily limit cannot work on until they have been on a Dock. */
    val noUsage: List<String> = emptyList(),
) {
    val isShared get() = scope is Scope.Shared
    val initialUser: UserPolicy get() = user ?: UserPolicy(version = 0)
    val sharedAlways: Set<String> get() = shared.alwaysOnApps ?: emptySet()

    /** Whether a device can do [cap]; with no device reporting anything yet, everything is offered, as the panel does. */
    fun supports(cap: String) = features.isEmpty() || cap in features

    /** What a User gets from Default: the shared policy as it is saved. */
    val sharedNow: EffectivePolicy get() = mergePolicy(shared, UserPolicy(version = 0))

    /** What changes when the saved policy does (not the apps and features, which can refresh without an edit being lost). */
    val signature: List<Any?> get() = listOf(shared, user, pin)
}

/** The edit state of the editor. One value per control; [initialDraft] reads it from the saved documents. */
data class Draft(
    // Shared fields.
    val mode: SharedPolicy.Mode,
    val blockedBehaviour: SharedPolicy.BlockedBehaviour,
    val listed: List<String>,
    val sharedAlwaysOn: List<String>,
    val newAccess: NewApps.Access,
    val newTimers: AppTimers,
    // A User's own choice for new apps: Default follows the shared policy, for the access and for the timer separately.
    val userNewLevel: UserNewLevel,
    val userNewTimers: AppTimers?,
    // User fields: one choice per app, and Default (no entry) follows the shared policy.
    val levels: Map<String, UserLevel>,
    val pinMode: PinMode,
    val pinDigits: String,
    val sharedInstalls: Boolean,
    val userInstalls: Tri,
    val sharedSwitching: Boolean,
    val userSwitching: Tri,
    val timers: Map<String, AppTimers>,
    val userTimers: Map<String, UserAppTimers>,
    val sharedReset: String,
    val userReset: String?,
    val sharedVolume: VolumeCap?,
    val userVolume: UserVolume,
    val sharedDocking: DockingConfig?,
    val userDocking: UserDocking,
    // What a timeout does. A User's holds only what differs from the shared one.
    val sharedTimeout: TimeoutSettings? = null,
    val userTimeout: TimeoutSettings? = null,
)

const val DEFAULT_RESET = "04:00"

private fun userNewLevelOf(access: NewApps.Access?) = when (access) {
    null -> UserNewLevel.Default
    NewApps.Access.BLOCKED -> UserNewLevel.Block
    NewApps.Access.ALLOWED -> UserNewLevel.Allow
    NewApps.Access.ALWAYS -> UserNewLevel.Always
}

private fun accessOf(level: UserNewLevel): NewApps.Access? = when (level) {
    UserNewLevel.Default -> null
    UserNewLevel.Block -> NewApps.Access.BLOCKED
    UserNewLevel.Allow -> NewApps.Access.ALLOWED
    UserNewLevel.Always -> NewApps.Access.ALWAYS
}

/** The stored timer template as the timers dialog edits it (its windows get ids for the editor only). */
fun timersFromNew(t: NewAppsTimer?, random: Random = Random): AppTimers =
    AppTimers(t?.limitMinutes, (t?.windows ?: emptyList()).map { TimeWindow(newWindowId("new", random), if (it.mode == NewAppsTimerWindowsInner.Mode.BLOCK) WindowMode.Block else WindowMode.Allow, it.days, it.from, it.to) })

/** A timers template as stored, or null when it sets no limit and no window. */
fun timerDoc(timers: AppTimers): NewAppsTimer? =
    if (timers.limit == null && timers.windows.isEmpty()) null
    else NewAppsTimer(
        limitMinutes = timers.limit,
        windows = timers.windows.takeIf { it.isNotEmpty() }?.map {
            NewAppsTimerWindowsInner(if (it.mode == WindowMode.Block) NewAppsTimerWindowsInner.Mode.BLOCK else NewAppsTimerWindowsInner.Mode.ALLOW, it.days.sorted(), it.from, it.to)
        },
    )

/** The `newApps` setting to store: nothing at all while it is Blocked with no timer, so an untouched policy stays as it was. */
fun newAppsDoc(access: NewApps.Access, timers: AppTimers): NewApps? {
    val timer = timerDoc(timers)
    return if (access == NewApps.Access.BLOCKED && timer == null) null else NewApps(access = access, timer = timer)
}

/** A User's own `newApps`: only what they changed. A custom timer with nothing set is stored as `{}` (no limits), which is not the same as following the shared one. */
fun userNewAppsDoc(level: UserNewLevel, timers: AppTimers?): NewApps? {
    if (level == UserNewLevel.Default && timers == null) return null
    return NewApps(access = accessOf(level), timer = timers?.let { timerDoc(it) ?: NewAppsTimer() })
}

/** A `timeout` setting to store: only what is set, and nothing at all when nothing is. */
fun timeoutDoc(t: TimeoutSettings?): TimeoutSettings? {
    val next = TimeoutSettings(allow = t?.allow, message = t?.message?.takeIf { it.isNotEmpty() }, warnMinutes = t?.warnMinutes)
    return next.takeIf { it != TimeoutSettings() }
}

/** `restrictions` with the two switches the editor owns set, or removed when a value is null. The other keys are kept as they are. */
fun withRestrictions(restrictions: Restrictions?, blockInstalls: Boolean?, blockUserSwitching: Boolean?): Restrictions? {
    val next = (restrictions ?: Restrictions()).copy(blockInstalls = blockInstalls, blockUserSwitching = blockUserSwitching)
    return if (next == Restrictions()) null else next
}

fun initialDraft(s: SavedPolicy, random: Random = Random): Draft {
    val sh = s.shared
    val iu = s.initialUser
    val sharedRules = sh.rules ?: emptyList()
    val userRules = iu.rules ?: emptyList()
    return Draft(
        mode = sh.mode ?: SharedPolicy.Mode.WHITELIST,
        blockedBehaviour = sh.blockedBehaviour ?: SharedPolicy.BlockedBehaviour.HIDDEN,
        listed = sh.apps?.toList() ?: emptyList(),
        sharedAlwaysOn = s.sharedAlways.toList(),
        newAccess = sh.newApps?.access ?: NewApps.Access.BLOCKED,
        newTimers = timersFromNew(sh.newApps?.timer, random),
        userNewLevel = userNewLevelOf(iu.newApps?.access),
        userNewTimers = iu.newApps?.timer?.let { timersFromNew(it, random) },
        levels = userLevelsFrom(iu, s.sharedAlways),
        pinMode = if (s.isShared || !s.pin.value.isNullOrEmpty()) PinMode.On else PinMode.Default,
        pinDigits = s.pin.value ?: "",
        sharedInstalls = sh.restrictions?.blockInstalls ?: true,
        userInstalls = iu.restrictions?.blockInstalls.tri(),
        // Block user switching is on unless a policy says otherwise, like Block installs.
        sharedSwitching = sh.restrictions?.blockUserSwitching ?: true,
        userSwitching = iu.restrictions?.blockUserSwitching.tri(),
        timers = timersFromRules(sharedRules),
        userTimers = userTimersFromRules(userRules, sharedRules),
        sharedReset = sh.dailyResetTime ?: DEFAULT_RESET,
        userReset = iu.dailyResetTime,
        sharedVolume = volumeFromRules(sharedRules),
        userVolume = userVolumeFromRules(userRules, sharedRules),
        sharedDocking = dockingFromRules(sharedRules),
        userDocking = userDockingFromRules(userRules, sharedRules),
        sharedTimeout = sh.timeout,
        userTimeout = iu.timeout,
    )
}

/** The documents a Save would write for a draft, and what they make of the policy. */
data class Docs(val shared: SharedPolicy, val user: UserPolicy, val effective: EffectivePolicy) {
    /** The document of this scope: what the PUT sends. */
    fun of(scope: Scope) = if (scope is Scope.Shared) shared else user
}

private fun <T> List<T>.orNull() = ifEmpty { null }

/** The draft written into the saved documents. Fields the editor does not touch are kept as they are. */
fun buildDocs(d: Draft, s: SavedPolicy): Docs {
    val isShared = s.isShared
    val initialShared = s.shared
    val initialUser = s.initialUser
    val sharedRules = initialShared.rules ?: emptyList()
    val userRules = initialUser.rules ?: emptyList()
    val sharedAlways = s.sharedAlways

    val newRulesShared = rulesWithDocking(rulesWithVolume(rulesFromTimers(d.timers, sharedRules), d.sharedVolume), d.sharedDocking)
    val newRulesUser = userRulesWithDocking(userRulesWithVolume(userRulesFromTimers(d.userTimers, userRules, sharedRules), d.userVolume, sharedRules), d.userDocking, sharedRules)

    // In a User's scope the shared policy is not edited, so it stays as it is saved.
    val sharedBase = if (isShared) initialShared.copy(
        mode = d.mode, blockedBehaviour = d.blockedBehaviour, apps = LinkedHashSet(d.listed), alwaysOnApps = LinkedHashSet(d.sharedAlwaysOn),
        newApps = newAppsDoc(d.newAccess, d.newTimers),
        timeout = timeoutDoc(d.sharedTimeout),
        restrictions = withRestrictions(initialShared.restrictions, d.sharedInstalls, d.sharedSwitching),
        rules = newRulesShared.orNull(),
        dailyResetTime = if (d.sharedReset == (initialShared.dailyResetTime ?: DEFAULT_RESET)) initialShared.dailyResetTime else d.sharedReset,
    ) else initialShared

    val userDoc = userDocFrom(d.levels, sharedAlways)
    val userBase = if (isShared) initialUser else initialUser.copy(
        whitelist = LinkedHashSet(userDoc.whitelist), blacklist = LinkedHashSet(userDoc.blacklist), alwaysOnApps = userDoc.alwaysOnApps?.let { LinkedHashSet(it) },
        newApps = userNewAppsDoc(d.userNewLevel, d.userNewTimers),
        timeout = timeoutDoc(d.userTimeout),
        restrictions = withRestrictions(initialUser.restrictions, d.userInstalls.value(), d.userSwitching.value()),
        rules = newRulesUser.orNull(), dailyResetTime = d.userReset,
    )

    // System apps with no icon are only managed while `showSystemApps` is on, so it is saved on when one of them has been given a
    // level other than Always, and left as it was until that changes. (They start as Always, which needs nothing.)
    val hiddenSystem = s.apps.filter { !it.launchable && it.system }.map { it.id }
    fun needsSystem(p: EffectivePolicy) = hiddenSystem.any { levelIn(p, it) != SharedLevel.Always }
    val none = UserPolicy(version = 0)
    val needsSystemNow = needsSystem(mergePolicy(sharedBase, if (isShared) none else userBase))
    // The saved side goes through the same normalising as the draft (`userDocFrom`), or a User whose lists the editor writes
    // differently would show unsaved changes from the start.
    val savedUserDoc = userDocFrom(userLevelsFrom(initialUser, sharedAlways), sharedAlways)
    val savedUser = if (isShared) initialUser else initialUser.copy(
        whitelist = LinkedHashSet(savedUserDoc.whitelist), blacklist = LinkedHashSet(savedUserDoc.blacklist), alwaysOnApps = savedUserDoc.alwaysOnApps?.let { LinkedHashSet(it) },
    )
    val needsSystemSaved = needsSystem(mergePolicy(initialShared, savedUser))
    val unchanged = needsSystemNow == needsSystemSaved
    val sharedSystem = if (unchanged) initialShared.showSystemApps else needsSystemNow
    val initialSystem = initialUser.showSystemApps.tri()
    // For a User, matching the shared policy clears their own value, so nothing stray is saved.
    val userSystem = when {
        unchanged -> initialSystem
        needsSystemNow == (initialShared.showSystemApps ?: false) -> Tri.Inherit
        needsSystemNow -> Tri.On
        else -> Tri.Off
    }
    val shared = sharedBase.copy(showSystemApps = sharedSystem)
    val user = userBase.copy(showSystemApps = userSystem.value())
    return Docs(shared, user, mergePolicy(shared, if (isShared) none else user))
}

/** What a level is in a merged policy. */
fun levelIn(p: EffectivePolicy, id: String): SharedLevel =
    if (appAccess(p, id) == AppAccess.BLOCKED) SharedLevel.Blocked else if (id in p.alwaysOnApps) SharedLevel.Always else SharedLevel.Allowed

/** The draft differs from what is saved, in the policy document. Putting a change back clears it. */
fun policyChanged(d: Draft, s: SavedPolicy, saved: Docs = buildDocs(initialDraft(s), s)): Boolean =
    buildDocs(d, s).of(s.scope) != saved.of(s.scope)

/** The offline PIN differs from what is saved. */
fun pinChanged(d: Draft, s: SavedPolicy): Boolean {
    val saved = initialDraft(s)
    return d.pinMode != saved.pinMode || (d.pinMode == PinMode.On && d.pinDigits != saved.pinDigits)
}

// ---- saving ----------------------------------------------------------------------------------------------------------

/** A PUT body: the document as the Server's strict input schema takes it (no `version`; unset fields left out). */
fun policyBody(doc: SharedPolicy): JsonObject = JsonObject(AdminJson.encodeToJsonElement(SharedPolicy.serializer(), doc).jsonObject - "version")

fun policyBody(doc: UserPolicy): JsonObject = JsonObject(AdminJson.encodeToJsonElement(UserPolicy.serializer(), doc).jsonObject - "version")

fun policyBody(doc: Docs, scope: Scope): JsonObject = if (scope is Scope.Shared) policyBody(doc.shared) else policyBody(doc.user)

/** How the PIN is written: its own endpoints change only the PIN. */
sealed interface PinCall {
    data object Clear : PinCall
    data class Set(val pin: String) : PinCall
}

fun pinCall(d: Draft): PinCall = when (d.pinMode) {
    PinMode.Default -> PinCall.Clear
    PinMode.On -> PinCall.Set(d.pinDigits)
}

fun pinPath(scope: Scope) = if (scope is Scope.Shared) "/api/admin/policy/shared/pin" else "/api/admin/policy/users/${(scope as Scope.User).id}/pin"

fun policyPath(scope: Scope) = if (scope is Scope.Shared) "/api/admin/policy/shared" else "/api/admin/policy/users/${(scope as Scope.User).id}"

// ---- checks ----------------------------------------------------------------------------------------------------------

/**
 * What stops a Save, said the way the Server would reject it but before asking (the panel only says "Could not save."):
 * a time window with no days never applies and the Server refuses it. [labelOf] names an app for the message.
 */
fun problems(d: Draft, labelOf: (String) -> String): List<String> {
    val out = mutableListOf<String>()
    fun check(where: String, windows: List<TimeWindow>) {
        val bad = windows.count { it.days.isEmpty() }
        if (bad > 0) out.add("$where: ${if (bad == 1) "a time window has" else "$bad time windows have"} no day picked. Pick at least one day, or remove it.")
    }
    for ((id, t) in d.timers.entries.sortedBy { it.key }) check(labelOf(id), t.windows)
    for ((id, t) in d.userTimers.entries.sortedBy { it.key }) check(labelOf(id), t.own)
    check("New apps", d.newTimers.windows)
    d.userNewTimers?.let { check("New apps", it.windows) }
    if (d.newTimers.windows.size > 50 || (d.userNewTimers?.windows?.size ?: 0) > 50) out.add("New apps: at most 50 time windows.")
    return out
}

// ---- edits -----------------------------------------------------------------------------------------------------------

/** Sets every app in [ids] to this shared level. */
fun Draft.setShared(ids: List<String>, level: SharedLevel): Draft {
    val next = withSharedLevel(mode, listed, sharedAlwaysOn, ids, level)
    return copy(listed = next.apps, sharedAlwaysOn = next.alwaysOnApps)
}

/** Sets every app in [ids] to this choice (Default removes the entry). */
fun Draft.setUser(ids: List<String>, level: UserLevel): Draft {
    val next = levels.toMutableMap()
    for (id in ids) if (level == UserLevel.Default) next.remove(id) else next[id] = level
    return copy(levels = next)
}

/** Writes a template over the timers of [ids]. Windows get ids of their own per app, as an app's rules are named after it. */
fun Draft.bulkTimers(ids: List<String>, template: AppTimers, random: Random = Random): Draft {
    val next = timers.toMutableMap()
    for (id in ids) {
        val t = AppTimers(template.limit, template.windows.map { it.copy(id = newWindowId(id, random)) })
        if (t.limit == null && t.windows.isEmpty()) next.remove(id) else next[id] = t
    }
    return copy(timers = next)
}

fun Draft.bulkUserTimers(ids: List<String>, template: UserAppTimers, random: Random = Random): Draft {
    val next = userTimers.toMutableMap()
    for (id in ids) {
        if (template.limit is UserLimit.Default && template.own.isEmpty()) next.remove(id)
        else next[id] = UserAppTimers(template.limit, emptyList(), template.own.map { it.copy(id = newWindowId(id, random)) })
    }
    return copy(userTimers = next)
}

/** The one choice every app has, or null when they differ (no segment is lit then). */
fun <L> commonLevel(levels: List<L>): L? = if (levels.isNotEmpty() && levels.all { it == levels[0] }) levels[0] else null

// ---- the app list ------------------------------------------------------------------------------------------------------

enum class Show(val label: String) { All("All apps"), Recent("Recently installed"), Blocked("Blocked"), Allowed("Allowed"), Always("Always") }

/** The rows of the app list: the apps, and ids the policy names that this list lacks (so they can be removed), under the System apps filter and the search. */
fun appRows(s: SavedPolicy, d: Draft, showSystem: Boolean, query: String): List<AppRow> {
    val named = (d.listed + d.sharedAlwaysOn + d.levels.keys + s.sharedAlways).filter { !isNeverBlocked(it) }
    val known = s.apps.map { it.toRow() }
    val unlisted = unlistedRows(named, known, if (s.isShared) emptyList() else s.allApps.map { it.toRow() })
    val q = query.trim().lowercase()
    return (known + unlisted)
        .filter { it.launchable || (it.system && showSystem) }
        .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.id.lowercase().contains(q) }
}

/** The shared level an app has in the merged policy of the draft. */
fun Docs.levelOf(id: String) = levelIn(effective, id)

fun showMatches(show: Show, level: SharedLevel) = when (show) {
    Show.All, Show.Recent -> true
    Show.Blocked -> level == SharedLevel.Blocked
    Show.Allowed -> level == SharedLevel.Allowed
    Show.Always -> level == SharedLevel.Always
}

/** The rows the list draws, in order. Recently installed is every app, newest first; those without a date keep their name order at the end. */
fun appsShown(rows: List<AppRow>, show: Show, levelOf: (String) -> SharedLevel): List<AppRow> {
    val matching = rows.filter { showMatches(show, levelOf(it.id)) }
    return if (show == Show.Recent) matching.sortedByDescending { it.installedAt ?: -1L } else matching
}
