package me.sandstorm.ruthless.admin.device

import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.sandstorm.ruthless.admin.versionLabel
import me.sandstorm.ruthless.admin.net.AdminApiException
import me.sandstorm.ruthless.admin.net.AdminClient
import me.sandstorm.ruthless.admin.net.AdminJson
import me.sandstorm.ruthless.admin.ui.readable

/** `POST /api/admin/devices/:id/current-app`: the app in front. `app` is null on the home screen. */
@Serializable
internal data class CurrentApp(val app: String? = null, val label: String? = null, val screenOn: Boolean? = null)

/** `GET /api/admin/settings/quick-sign-in`: whether it is on, the saved email, and whether a password is saved. */
@Serializable
data class SignInState(val enabled: Boolean = true, val email: String? = null, val passwordSet: Boolean = false)

/** One row of `GET /api/admin/users` (what the device dialog's User picker needs). */
@Serializable
internal data class UserChoice(val id: String, val name: String)

@Serializable
internal data class UserChoices(val users: List<UserChoice> = emptyList())

/** A command's state, from `GET /api/admin/devices/:id/commands` or `/docks/:id/commands`. `status` is pending, done, failed or expired. */
@Serializable
internal data class CommandStatus(val id: String, val status: String, val detail: String? = null)

@Serializable
internal data class CommandList(val commands: List<CommandStatus> = emptyList())

/** The answer to the Type email and Type password buttons, and the Update button's `commandId`. */
@Serializable
internal data class StartedCommand(val commandId: String, val dockId: String? = null)

/** What the Server says when a live action cannot run (`error` of its answer). */
private val LIVE_WHY = mapOf(
    "offline" to "The device is offline.",
    "timeout" to "The device did not answer in time.",
    "refused" to "This Guard is too old for that. Update it first.",
    "failed" to "The device could not do it.",
)

/**
 * The sentence for a failed live action, as the panel's `why`: the tablet's own detail when it said "failed", else the
 * Server's message, else the sentence for the error code, else [fallback].
 */
internal fun liveWhy(error: String?, message: String?, detail: String?, fallback: String): String =
    if (!detail.isNullOrBlank() && error == "failed") detail else message ?: error?.let { LIVE_WHY[it] } ?: fallback

/** [liveWhy] for a thrown error: reads `error`, `message` and `detail` from an error answer's JSON. */
internal fun Throwable.liveWhy(fallback: String): String {
    if (this !is AdminApiException) return readable()
    val obj = runCatching { AdminJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
    fun field(name: String) = runCatching { obj?.get(name)?.jsonPrimitive?.contentOrNull }.getOrNull()
    return liveWhy(field("error") ?: error, field("message"), field("detail"), fallback)
}

/**
 * Follows a command until the Server says it is no longer pending: asks [listPath] (a `.../commands` listing) every
 * [everyMs] for up to [tries] times. Null when it never finished, or when it dropped out of the newest commands.
 */
internal suspend fun AdminClient.awaitCommand(listPath: String, commandId: String, tries: Int, everyMs: Long = 1000): CommandStatus? {
    var left = tries
    while (left-- > 0) {
        delay(everyMs)
        val list = try {
            AdminJson.decodeFromJsonElement(CommandList.serializer(), get(listPath))
        } catch (_: IOException) {
            continue
        } catch (_: SerializationException) {
            continue
        }
        val c = list.commands.firstOrNull { it.id == commandId } ?: continue
        if (c.status != "pending") return c
    }
    return null
}

/** "3 min ago", "2 d ago" (`ago` in `server/src/lib/ago.ts`). A null time is "never". */
fun agoText(ts: Long?, now: Long = System.currentTimeMillis()): String {
    if (ts == null) return "never"
    val s = maxOf(0L, Math.round((now - ts) / 1000.0))
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}

/** The facts line under a device's name: seen, battery, OS (when [showOs]), Guard version. Offline-only "Seen" as in the panel. */
fun deviceMeta(d: DeviceCard, showOs: Boolean = false, now: Long = System.currentTimeMillis()): List<String> = listOfNotNull(
    if (d.online) null else if (d.lastSeenAt == null) "Not seen yet" else "Seen ${agoText(d.lastSeenAt, now)}",
    d.batteryPercent?.let { "$it%${if (d.charging == true) " charging" else ""}" },
    if (showOs) d.osVersion else null,
    d.version?.let { "Guard v${versionLabel(it)}" },
)

/** The facts line of the dialog's header: OS, when it was paired, and when it was last seen (offline only). */
fun deviceDialogFacts(d: DeviceCard, now: Long = System.currentTimeMillis()): String = listOfNotNull(
    d.osVersion,
    "Paired ${agoText(d.pairedAt, now)}",
    if (d.online || d.lastSeenAt == null) null else "Seen ${agoText(d.lastSeenAt, now)}",
).joinToString(" · ")

/** What the Live tab says is in front: nothing while unknown, "Screen off", "Home screen", else the app's label or package. */
internal fun frontText(c: CurrentApp?, needsUsage: Boolean = false): String? = when {
    c == null -> null
    c.screenOn == false -> "Screen off"
    needsUsage -> null // Without usage access it would say Home screen whatever is open.
    c.app == null -> "Home screen"
    else -> c.label ?: c.app
}

/** The state line under the Guard row of the Settings tab. */
fun guardText(d: DeviceCard): String = when {
    d.version == null -> "Version not known"
    d.outdated && d.latestVersion != null -> "v${versionLabel(d.version)}, v${versionLabel(d.latestVersion)} is available"
    else -> "v${versionLabel(d.version)}, up to date"
}

/** The Update button's reasons. */
internal val UPDATE_WHY = mapOf(
    "offline" to "The device is offline. It updates when it reconnects, or from a Dock.",
    "up_to_date" to "Already up to date.",
    "no_apk" to "The Server has no Guard APK to hand out.",
)

/** The Type email and Type password buttons' reasons. */
internal val TYPE_WHY = mapOf(
    "disabled" to "Quick sign in is off. Switch it on under Settings first.",
    "nothing_saved" to "Save it under Settings > Quick sign in first.",
    "not_docked" to "The device has to be in a Dock that is online and up to date.",
    "dock_offline" to "The Dock is offline.",
)
