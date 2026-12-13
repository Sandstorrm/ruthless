package me.sandstorm.ruthless.admin.policy

import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy

// How the editor's per-app selector maps onto the stored policy documents. A port of server/src/lib/policy-levels.ts:
// keep the two identical (schema/MERGE.md).
//
// Shared policy: Blocked, Allowed or Always. Which list "allowed" means being in depends on the mode (the whitelist lists
// allowed apps, the blacklist lists blocked ones), and Always also puts the app in `alwaysOnApps`.
//
// A User: Default, Allow, Block or Always. Default follows the shared policy for both access and always-on. A User's own
// `alwaysOnApps` replaces the shared list as a whole, so it is written only when the User's choices make it differ from the
// shared list; otherwise the User keeps following it.

enum class SharedLevel(val label: String) { Blocked("Block"), Allowed("Allow"), Always("Always") }

enum class UserLevel(val label: String) { Default("Default"), Allow("Allow"), Block("Block"), Always("Always") }

private fun toggle(list: List<String>, id: String, on: Boolean): List<String> =
    if (on) (if (id in list) list else list + id) else list.filter { it != id }

internal fun sameSet(a: Collection<String>, b: Collection<String>) = a.size == b.size && a.all { it in b }

fun sharedLevelOf(mode: SharedPolicy.Mode, listed: Collection<String>, alwaysOn: Collection<String>, id: String): SharedLevel {
    val allowed = if (mode == SharedPolicy.Mode.WHITELIST) id in listed else id !in listed
    return if (!allowed) SharedLevel.Blocked else if (id in alwaysOn) SharedLevel.Always else SharedLevel.Allowed
}

/** The two shared lists after setting these apps to [level]. */
data class SharedLists(val apps: List<String>, val alwaysOnApps: List<String>)

fun withSharedLevel(mode: SharedPolicy.Mode, listed: List<String>, alwaysOn: List<String>, ids: List<String>, level: SharedLevel): SharedLists {
    var apps = listed
    var always = alwaysOn
    for (id in ids) {
        val allowed = level != SharedLevel.Blocked
        apps = toggle(apps, id, if (mode == SharedPolicy.Mode.WHITELIST) allowed else !allowed)
        always = toggle(always, id, level == SharedLevel.Always)
    }
    return SharedLists(apps, always)
}

/** Only apps with a choice other than Default have an entry. */
fun userLevelsFrom(user: UserPolicy, sharedAlways: Collection<String>): Map<String, UserLevel> {
    val white = user.whitelist ?: emptySet()
    val black = user.blacklist ?: emptySet()
    val own = user.alwaysOnApps
    val levels = LinkedHashMap<String, UserLevel>()
    for (id in LinkedHashSet<String>().apply { addAll(white); addAll(black); if (own != null) addAll(own) }) {
        val shared = id in sharedAlways
        val allowed = id in white
        val always = if (own != null) id in own else shared
        when {
            id in black -> levels[id] = UserLevel.Block
            allowed -> levels[id] = if (always) UserLevel.Always else UserLevel.Allow
            own != null && id !in own && shared -> levels[id] = UserLevel.Allow
            own != null && id in own && !shared -> levels[id] = UserLevel.Always
        }
    }
    return levels
}

/** The lists to save for these choices, in a stable order. [alwaysOnApps] is null when the User keeps following the shared list. */
data class UserDoc(val whitelist: List<String>, val blacklist: List<String>, val alwaysOnApps: List<String>?)

fun userDocFrom(levels: Map<String, UserLevel>, sharedAlways: Collection<String>): UserDoc {
    val ids = levels.keys.sorted()
    val whitelist = ids.filter { levels[it] == UserLevel.Allow || levels[it] == UserLevel.Always }
    val blacklist = ids.filter { levels[it] == UserLevel.Block }
    fun level(id: String) = levels[id] ?: UserLevel.Default
    val resolved = (sharedAlways + ids).distinct().filter { level(it) == UserLevel.Always || (level(it) == UserLevel.Default && it in sharedAlways) }.sorted()
    return UserDoc(whitelist, blacklist, if (sameSet(resolved, sharedAlways)) null else resolved)
}

/** A row of the app list: an installed app, or an id the policy names that no device of this list reported. */
data class AppRow(val id: String, val label: String, val launchable: Boolean, val system: Boolean, val unknown: Boolean = false, val installedAt: Long? = null) {
    /** Apps with no friendly name show the last part of the package name; the whole name goes under it. */
    val title: String get() = if (label == id) id.split('.').lastOrNull { it.isNotEmpty() } ?: id else label
}

fun InstalledApp.toRow() = AppRow(id, label, launchable, system, installedAt = installedAt)

/**
 * Rows for ids the policy names but this list's apps do not include. An app another device has reported keeps its real
 * flags, so it follows the System apps filter like any other. An id nobody ever reported has no known icon, so it counts as
 * a system app with no icon (what the Server adds to Always itself) and only shows while System apps is on.
 */
fun unlistedRows(ids: Collection<String>, known: List<AppRow>, elsewhere: List<AppRow>): List<AppRow> {
    val have = known.mapTo(HashSet()) { it.id }
    val other = elsewhere.associateBy { it.id }
    return ids.distinct().filter { it !in have }.map { other[it] ?: AppRow(it, it, launchable = false, system = true, unknown = true) }
}

/** Packages the Guard never blocks, whatever the policy says (server/src/lib/protected-apps.ts). The panel offers no choice or timer for them. */
private val NEVER_BLOCKED = setOf("me.sandstorm.ruthless.guard", "android", "com.android.systemui")

fun isNeverBlocked(id: String) = id in NEVER_BLOCKED
