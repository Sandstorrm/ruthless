package me.sandstorm.ruthless.admin.policy

import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.sandstorm.ruthless.core.model.Rule

// How the editor's timers, Volume and Docking settings map onto `rules` in the policy documents. A port of
// server/src/lib/timer-rules.ts, volume-rules.ts and docking-rules.ts: keep them identical (schema/MERGE.md, RULES.md).
//
// Only the `daily_limit` and `schedule` rules are read and written by the timers, `volume_cap` by Volume and `docking` by
// Docking; rules of any other type pass through untouched.

// ---- timers --------------------------------------------------------------------------------------------------------

enum class WindowMode(val value: String) { Allow("allow"), Block("block") }

/** One time window. [days] are ISO weekdays, 1 = Monday. */
data class TimeWindow(val id: String, val mode: WindowMode, val days: List<Int>, val from: String, val to: String)

/** The timers of one app: a daily limit (absent: none) and any number of windows. */
data class AppTimers(val limit: Int? = null, val windows: List<TimeWindow> = emptyList())

/** A User's daily limit for an app: follow the shared one, switch it off, or their own value. */
sealed interface UserLimit {
    data object Default : UserLimit
    data object None : UserLimit
    data class Set(val minutes: Int) : UserLimit
}

/** A User's timers for an app. [off] holds ids of shared windows switched off for them, [own] their own windows. */
data class UserAppTimers(val limit: UserLimit = UserLimit.Default, val off: List<String> = emptyList(), val own: List<TimeWindow> = emptyList())

private const val LIMIT = "daily_limit"
private const val SCHEDULE = "schedule"

private fun isManaged(r: Rule) = r.type == LIMIT || r.type == SCHEDULE

fun limitId(app: String) = "limit:$app"

private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

/** A window id of its own: rule ids are named after the app. */
fun newWindowId(app: String, random: Random = Random) = "window:$app:" + (1..6).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

private fun sortDays(days: Collection<Int>) = days.distinct().sorted()

private fun limitRule(id: String, app: String, minutes: Int, enabled: Boolean? = null) =
    Rule(id = id, type = LIMIT, enabled = if (enabled == false) false else null, params = buildJsonObject { put("app", app); put("minutes", minutes) })

private fun windowRule(w: TimeWindow, app: String, enabled: Boolean? = null) = Rule(
    id = w.id, type = SCHEDULE, enabled = if (enabled == false) false else null,
    params = buildJsonObject {
        put("app", app)
        put("mode", w.mode.value)
        put("days", JsonArray(sortDays(w.days).map { JsonPrimitive(it) }))
        put("from", w.from)
        put("to", w.to)
    },
)

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

/** A JSON number (not a string), as a double. */
private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

private fun readWindow(r: Rule): Pair<String, TimeWindow>? {
    val p = r.params
    val app = p.str("app") ?: return null
    val days = p["days"] as? JsonArray ?: return null
    val from = p.str("from") ?: return null
    val to = p.str("to") ?: return null
    val nums = days.mapNotNull { (it as? JsonPrimitive)?.takeIf { x -> !x.isString }?.doubleOrNull?.toInt() }
    return app to TimeWindow(r.id, if (p.str("mode") == "block") WindowMode.Block else WindowMode.Allow, sortDays(nums), from, to)
}

private fun readLimit(r: Rule): Pair<String, Int>? {
    val app = r.params.str("app") ?: return null
    val minutes = r.params.num("minutes") ?: return null
    return app to minutes.toInt()
}

/** The apps' timers in a rule list. Disabled rules are skipped. For the shared policy, and for the merged (effective) rules. */
fun timersFromRules(rules: List<Rule>): Map<String, AppTimers> {
    val limits = LinkedHashMap<String, Int>()
    val windows = LinkedHashMap<String, MutableList<TimeWindow>>()
    val order = LinkedHashSet<String>()
    for (r in rules) {
        if (r.enabled == false) continue
        if (r.type == LIMIT) {
            val (app, minutes) = readLimit(r) ?: continue
            order.add(app)
            limits[app] = minOf(limits[app] ?: Int.MAX_VALUE, minutes)
        } else if (r.type == SCHEDULE) {
            val (app, w) = readWindow(r) ?: continue
            order.add(app)
            windows.getOrPut(app) { mutableListOf() }.add(w)
        }
    }
    return order.associateWith { AppTimers(limits[it], windows[it] ?: emptyList()) }
}

/** [rules] with every limit and schedule replaced by [timers]. Other rules stay, in order; the new ones follow. */
fun rulesFromTimers(timers: Map<String, AppTimers>, rules: List<Rule>): List<Rule> {
    val generated = timers.keys.sorted().flatMap { app ->
        val t = timers.getValue(app)
        listOfNotNull(t.limit?.let { limitRule(limitId(app), app, it) }) + t.windows.map { windowRule(it, app) }
    }
    // Keep a rule's place when it is still there, so saving without a change does not reorder the document.
    val before = rules.withIndex().associate { it.value.id to it.index }
    val ordered = generated.sortedBy { before[it.id] ?: Int.MAX_VALUE }
    return rules.filter { !isManaged(it) } + ordered
}

private fun sharedLimitsOf(shared: List<Rule>): Map<String, Pair<String, Int>> {
    val result = LinkedHashMap<String, Pair<String, Int>>()
    for (r in shared) {
        if (r.type != LIMIT || r.enabled == false) continue
        val (app, minutes) = readLimit(r) ?: continue
        if (app !in result) result[app] = r.id to minutes
    }
    return result
}

/** A User's choices for each app, read from their rules against the shared ones. */
fun userTimersFromRules(user: List<Rule>, shared: List<Rule>): Map<String, UserAppTimers> {
    val sharedLimits = sharedLimitsOf(shared)
    val sharedIds = shared.filter { it.type == SCHEDULE }.mapTo(HashSet()) { it.id }
    val result = LinkedHashMap<String, UserAppTimers>()
    fun of(app: String) = result.getOrPut(app) { UserAppTimers() }
    for (r in user) {
        if (r.type == LIMIT) {
            val (app, minutes) = readLimit(r) ?: continue
            val s = sharedLimits[app]
            if (r.enabled == false) {
                if (s != null) result[app] = of(app).copy(limit = UserLimit.None)
            } else if (s == null || s.second != minutes) {
                result[app] = of(app).copy(limit = UserLimit.Set(minutes))
            }
        } else if (r.type == SCHEDULE) {
            val (app, w) = readWindow(r) ?: continue
            if (r.id in sharedIds) {
                if (r.enabled == false) result[app] = of(app).let { it.copy(off = it.off + r.id) }
            } else if (r.enabled != false) {
                result[app] = of(app).let { it.copy(own = it.own + w) }
            }
        }
    }
    return result
}

/** [user] with every limit and schedule replaced by what [timers] say. Choices that match the shared policy write nothing. */
fun userRulesFromTimers(timers: Map<String, UserAppTimers>, user: List<Rule>, shared: List<Rule>): List<Rule> {
    val sharedLimits = sharedLimitsOf(shared)
    val sharedWindows = shared.filter { it.type == SCHEDULE }.associateBy { it.id }
    val generated = mutableListOf<Rule>()
    for (app in timers.keys.sorted()) {
        val t = timers.getValue(app)
        val s = sharedLimits[app]
        val limit = t.limit
        if (limit is UserLimit.None && s != null) generated.add(limitRule(s.first, app, s.second, enabled = false))
        if (limit is UserLimit.Set && limit.minutes != s?.second) generated.add(limitRule(s?.first ?: limitId(app), app, limit.minutes))
        for (id in t.off) {
            val w = sharedWindows[id]?.let { readWindow(it) } ?: continue
            generated.add(windowRule(w.second, w.first, enabled = false))
        }
        for (w in t.own) generated.add(windowRule(w, app))
    }
    val before = user.withIndex().associate { it.value.id to it.index }
    val ordered = generated.sortedBy { before[it.id] ?: Int.MAX_VALUE }
    return user.filter { !isManaged(it) } + ordered
}

private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** "Mon–Fri", "Sat, Sun", "Every day". */
fun describeDays(days: List<Int>): String {
    val d = sortDays(days)
    if (d.size == 7) return "Every day"
    if (d.size > 2 && d.withIndex().all { (i, x) -> i == 0 || x == d[i - 1] + 1 }) return "${DAY_NAMES[d.first() - 1]}–${DAY_NAMES[d.last() - 1]}"
    return d.joinToString(", ") { DAY_NAMES[it - 1] }
}

fun describeWindow(w: TimeWindow) = "${if (w.mode == WindowMode.Block) "Blocked" else "Only"} ${describeDays(w.days)} ${w.from}–${w.to}"

/** "30 min/day · Only Mon–Fri 15:00–18:00", or "No limits". */
fun describeTimers(t: AppTimers?): String {
    if (t == null) return "No limits"
    val parts = listOfNotNull(t.limit?.let { if (it == 0) "Blocked all day" else "$it min/day" }) + t.windows.map { describeWindow(it) }
    return if (parts.isEmpty()) "No limits" else parts.joinToString(" · ")
}

// ---- volume --------------------------------------------------------------------------------------------------------

/** [maxPercent]: media volume, percent of the range. [headphoneMaxPercent]: while the sound goes to headphones; absent: the same. */
data class VolumeCap(val maxPercent: Int, val headphoneMaxPercent: Int? = null)

/** A User's volume cap: follow the shared one, switch it off (a disabled rule that also keeps a later shared cap away), or their own. */
sealed interface UserVolume {
    data object Default : UserVolume
    data object Off : UserVolume
    data class Set(val cap: VolumeCap) : UserVolume
}

private const val VOLUME_TYPE = "volume_cap"
const val VOLUME_ID = "volume"
const val FIRST_CAP = 60

private fun readCap(r: Rule): VolumeCap? {
    val max = r.params.num("maxPercent") ?: return null
    return VolumeCap(max.toInt(), r.params.num("headphoneMaxPercent")?.toInt())
}

private fun capRule(id: String, cap: VolumeCap, enabled: Boolean? = null) = Rule(
    id = id, type = VOLUME_TYPE, enabled = if (enabled == false) false else null,
    params = buildJsonObject { put("maxPercent", cap.maxPercent); cap.headphoneMaxPercent?.let { put("headphoneMaxPercent", it) } },
)

/** The first enabled cap in a rule list, with its rule id. */
private fun firstCap(rules: List<Rule>): Pair<String, VolumeCap>? {
    for (r in rules) {
        if (r.type != VOLUME_TYPE || r.enabled == false) continue
        val cap = readCap(r) ?: continue
        return r.id to cap
    }
    return null
}

fun volumeFromRules(rules: List<Rule>): VolumeCap? = firstCap(rules)?.second

/** [rules] with the volume cap set to [cap], or removed when it is null. Other rules stay; the cap keeps its place. */
fun rulesWithVolume(rules: List<Rule>, cap: VolumeCap?): List<Rule> {
    val existing = rules.indexOfFirst { it.type == VOLUME_TYPE }
    val others = rules.filter { it.type != VOLUME_TYPE }
    if (cap == null) return others
    val rule = capRule(rules.getOrNull(existing)?.id ?: VOLUME_ID, cap)
    return if (existing < 0) others + rule else rules.subList(0, existing) + rule + rules.subList(existing + 1, rules.size).filter { it.type != VOLUME_TYPE }
}

/** A User's choice, read from their rules against the shared ones. */
fun userVolumeFromRules(user: List<Rule>, shared: List<Rule>): UserVolume {
    val s = firstCap(shared)
    for (r in user) {
        if (r.type != VOLUME_TYPE) continue
        val cap = readCap(r) ?: continue
        // A disabled cap rule is "Off", with or without a shared cap: with none it holds the place, so a shared cap set later does not reach this User.
        if (r.enabled == false) return UserVolume.Off
        if (cap != s?.second) return UserVolume.Set(cap)
    }
    return UserVolume.Default
}

/** [user] with the cap rule written from [choice]. A choice that matches the shared policy writes nothing. */
fun userRulesWithVolume(user: List<Rule>, choice: UserVolume, shared: List<Rule>): List<Rule> {
    val s = firstCap(shared)
    val others = user.filter { it.type != VOLUME_TYPE }
    return when {
        choice is UserVolume.Off -> others + capRule(s?.first ?: VOLUME_ID, s?.second ?: VolumeCap(FIRST_CAP), enabled = false)
        choice is UserVolume.Set && choice.cap != s?.second -> others + capRule(s?.first ?: VOLUME_ID, choice.cap)
        else -> others
    }
}

/** "Media 60%, headphones 40%". */
fun describeVolume(cap: VolumeCap?): String {
    if (cap == null) return "No cap"
    val phones = if (cap.headphoneMaxPercent != null && cap.headphoneMaxPercent < cap.maxPercent) ", headphones ${cap.headphoneMaxPercent}%" else ""
    return "Media ${cap.maxPercent}%$phones"
}

// ---- docking -------------------------------------------------------------------------------------------------------

/** A rule's penalty: subtract time, a restricted day, or none (a miss is then only logged). */
sealed interface PenaltyChoice {
    data class SubtractTime(val minutes: Int) : PenaltyChoice
    data object RestrictedDay : PenaltyChoice
    data object None : PenaltyChoice
}

/** [deadline]: time of day the tablet has to be docked. [durationMinutes]: how long it has to stay docked after it (0: docked at the deadline is enough). */
data class DockingConfig(val deadline: String, val durationMinutes: Int, val penalty: PenaltyChoice)

sealed interface UserDocking {
    data object Default : UserDocking
    data object Off : UserDocking
    data class Set(val config: DockingConfig) : UserDocking
}

private const val DOCKING_TYPE = "docking"
const val DOCKING_ID = "docking"

/** What a switched-on rule starts as. */
val FIRST_DOCKING = DockingConfig("21:00", 0, PenaltyChoice.SubtractTime(30))

private fun readConfig(r: Rule): DockingConfig? {
    val p = r.params
    val deadline = p.str("deadline") ?: return null
    val pen = p["penalty"] as? JsonObject
    val minutes = (pen?.get("params") as? JsonObject)?.num("minutes")
    val penalty: PenaltyChoice = when (pen?.str("type")) {
        "restricted_day" -> PenaltyChoice.RestrictedDay
        "none" -> PenaltyChoice.None
        "subtract_time" -> PenaltyChoice.SubtractTime((minutes ?: return null).toInt())
        else -> return null
    }
    return DockingConfig(deadline, p.num("durationMinutes")?.toInt() ?: 0, penalty)
}

private fun configRule(id: String, c: DockingConfig, enabled: Boolean? = null) = Rule(
    id = id, type = DOCKING_TYPE, enabled = if (enabled == false) false else null,
    params = buildJsonObject {
        put("deadline", c.deadline)
        if (c.durationMinutes > 0) put("durationMinutes", c.durationMinutes)
        put("penalty", when (val p = c.penalty) {
            is PenaltyChoice.RestrictedDay -> buildJsonObject { put("type", "restricted_day") }
            is PenaltyChoice.None -> buildJsonObject { put("type", "none") }
            is PenaltyChoice.SubtractTime -> buildJsonObject { put("type", "subtract_time"); put("params", buildJsonObject { put("minutes", p.minutes) }) }
        })
    },
)

private fun firstConfig(rules: List<Rule>): Pair<String, DockingConfig>? {
    for (r in rules) {
        if (r.type != DOCKING_TYPE || r.enabled == false) continue
        val config = readConfig(r) ?: continue
        return r.id to config
    }
    return null
}

fun dockingFromRules(rules: List<Rule>): DockingConfig? = firstConfig(rules)?.second

/** [rules] with the docking rule set to [config], or removed when it is null. Other rules stay; the docking rule keeps its place. */
fun rulesWithDocking(rules: List<Rule>, config: DockingConfig?): List<Rule> {
    val existing = rules.indexOfFirst { it.type == DOCKING_TYPE }
    val others = rules.filter { it.type != DOCKING_TYPE }
    if (config == null) return others
    val rule = configRule(rules.getOrNull(existing)?.id ?: DOCKING_ID, config)
    return if (existing < 0) others + rule else rules.subList(0, existing) + rule + rules.subList(existing + 1, rules.size).filter { it.type != DOCKING_TYPE }
}

/** A User's choice, read from their rules against the shared ones. */
fun userDockingFromRules(user: List<Rule>, shared: List<Rule>): UserDocking {
    val s = firstConfig(shared)
    for (r in user) {
        if (r.type != DOCKING_TYPE) continue
        val config = readConfig(r) ?: continue
        // A disabled docking rule is "Off", with or without a shared rule: with none it still holds the place, so a shared rule switched on later does not reach this User.
        if (r.enabled == false) return UserDocking.Off
        if (config != s?.second) return UserDocking.Set(config)
    }
    return UserDocking.Default
}

/** [user] with the docking rule written from [choice]. A choice that matches the shared policy writes nothing. */
fun userRulesWithDocking(user: List<Rule>, choice: UserDocking, shared: List<Rule>): List<Rule> {
    val s = firstConfig(shared)
    val others = user.filter { it.type != DOCKING_TYPE }
    return when {
        choice is UserDocking.Off -> others + configRule(s?.first ?: DOCKING_ID, s?.second ?: FIRST_DOCKING, enabled = false)
        choice is UserDocking.Set && choice.config != s?.second -> others + configRule(s?.first ?: DOCKING_ID, choice.config)
        else -> others
    }
}

/** "Docked at 21:00 and for 30 min after; 30 min off the limits next day". */
fun describeDocking(c: DockingConfig?): String {
    if (c == null) return "No docking rule"
    val stay = if (c.durationMinutes > 0) " and for ${c.durationMinutes} min after" else ""
    val penalty = when (val p = c.penalty) {
        is PenaltyChoice.RestrictedDay -> "a restricted day next day"
        is PenaltyChoice.None -> "no penalty"
        is PenaltyChoice.SubtractTime -> "${p.minutes} min off the limits next day"
    }
    return "Docked at ${c.deadline}$stay; $penalty"
}
