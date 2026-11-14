package me.sandstorm.ruthless.core.policy

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.InstalledApp
import me.sandstorm.ruthless.core.model.NewApps
import me.sandstorm.ruthless.core.model.NewAppsTimerWindowsInner
import me.sandstorm.ruthless.core.model.Rule
import me.sandstorm.ruthless.core.model.SharedPolicy

/**
 * New apps (schema/MERGE.md, "New apps"). The Server writes the same decision into the shared policy when it first sees an
 * app (`server/src/lib/new-apps.ts`); this applies it in memory to apps the Server has not seen yet, so a new app is
 * handled at once, even offline. The two must behave identically.
 */
enum class NewLevel { BLOCKED, ALLOWED, ALWAYS }

/** New: the policy tracks known apps, and the app is in neither `knownApps` nor the shared `apps`. */
fun isNewApp(p: EffectivePolicy, id: String): Boolean {
    val known = p.knownApps ?: return false
    return id !in known && id !in p.apps
}

/** A system app with no launcher icon (what the System apps filter reveals) starts as Always, never Blocked. */
fun newAppLevel(p: EffectivePolicy, hasLauncherIcon: Boolean, isSystem: Boolean): NewLevel {
    if (isSystem && !hasLauncherIcon) return NewLevel.ALWAYS
    return when (p.newApps.access ?: NewApps.Access.BLOCKED) {
        NewApps.Access.BLOCKED -> NewLevel.BLOCKED
        NewApps.Access.ALLOWED -> NewLevel.ALLOWED
        NewApps.Access.ALWAYS -> NewLevel.ALWAYS
    }
}

/** The rules a new app's timer template becomes: its limit, and one schedule per window. */
fun newAppRules(p: EffectivePolicy, app: String): List<Rule> {
    val t = p.newApps.timer ?: return emptyList()
    val limit = t.limitMinutes?.let { listOf(Rule(id = "limit:$app", type = "daily_limit", params = buildJsonObject { put("app", app); put("minutes", it) })) } ?: emptyList()
    val windows = (t.windows ?: emptyList()).mapIndexed { i, w ->
        Rule(
            id = "window:$app:new$i", type = "schedule",
            params = buildJsonObject {
                put("app", app)
                put("mode", if (w.mode == NewAppsTimerWindowsInner.Mode.BLOCK) "block" else "allow")
                put("days", JsonArray(w.days.toSortedSet().map { JsonPrimitive(it) }))
                put("from", w.from)
                put("to", w.to)
            },
        )
    }
    return limit + windows
}

/** [p] as if every new app in [installed] were already in the lists at the level it starts at. [p] itself when none is new. */
fun withNewApps(p: EffectivePolicy, installed: Collection<InstalledApp>): EffectivePolicy {
    val fresh = installed.filter { isNewApp(p, it.id) }
    if (fresh.isEmpty()) return p
    val whitelist = p.mode == SharedPolicy.Mode.WHITELIST
    var apps = p.apps
    var always = p.alwaysOnApps
    val rules = p.rules.toMutableList()
    val ruleIds = rules.mapTo(HashSet()) { it.id }
    for (a in fresh) {
        val level = newAppLevel(p, a.launchable, a.system)
        val allowed = level != NewLevel.BLOCKED
        // Whitelist: listed means allowed. Blacklist: listed means blocked.
        apps = if (whitelist == allowed) apps + a.id else apps - a.id
        if (level == NewLevel.ALWAYS) always = always + a.id
        // Timers are independent of access, but the always-on system apps with no icon get none.
        if (!(a.system && !a.launchable)) newAppRules(p, a.id).filter { ruleIds.add(it.id) }.forEach { rules.add(it) }
    }
    return p.copy(apps = apps, alwaysOnApps = always, rules = rules)
}
