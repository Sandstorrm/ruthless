package me.sandstorm.ruthless.admin.settings

import me.sandstorm.ruthless.admin.versionLabel
import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

// ---- What the Server's settings routes answer (`GET /api/admin/settings/...`, `GET /api/admin/docks`) -----------------

@Serializable data class ServerUrlDto(val serverUrl: String? = null)
@Serializable data class TimeZoneDto(val timeZone: String = "")
@Serializable data class HeartbeatDto(val intervalMs: Long = Heartbeat.DEFAULT_MS)
@Serializable data class GrantsDto(val countTowardsLimits: Boolean = true)
@Serializable data class PlayStoreDto(val whileDocked: Boolean = true)
@Serializable data class QuickSignInDto(val enabled: Boolean = false, val email: String? = null, val passwordSet: Boolean = false)
@Serializable data class WifiDto(val ssid: String? = null, val security: String = "WPA", val hidden: Boolean = false, val passwordSet: Boolean = false)

@Serializable
data class DockDto(
    val id: String,
    val name: String = "Dock",
    val platform: String? = null,
    val hostname: String? = null,
    /** The repo version it reports; null before its first report. */
    val version: Int? = null,
    val pairedAt: Long = 0,
    val lastSeenAt: Long? = null,
    val online: Boolean = false,
    val removalRequestedAt: Long? = null,
    val canSelfManage: Boolean = false,
)

@Serializable data class DocksDto(val docks: List<DockDto> = emptyList(), val serverVersion: Int = 0)

/** The answer of `POST /api/admin/docks/codes`: a one-time code and the two commands that carry it. */
@Serializable data class DockCodeDto(val code: String, val expiresAt: Long, val run: String, val install: String)

@Serializable data class CommandDto(val id: String, val status: String, val detail: String? = null)
@Serializable data class CommandsDto(val commands: List<CommandDto> = emptyList())

/** The answer of `POST /api/admin/docks/:id/update` and `/remove`. [online] is only in the remove answer. */
@Serializable data class DockCommandStartedDto(val commandId: String, val online: Boolean = true, val version: Int? = null)

// ---- Server URL --------------------------------------------------------------------------------------------------------

object ServerUrlRules {
    /**
     * Cleans up a Server URL typed by hand the way the Server does (`parseServerUrl`): http or https only, no login, query or
     * fragment, no trailing slash, a default port dropped. Null when it is not usable.
     */
    fun parse(input: String): String? {
        val uri = try {
            URI(input.trim())
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val port = uri.port.takeIf { it != -1 && !(it == 80 && scheme == "http") && !(it == 443 && scheme == "https") }
        val path = (uri.rawPath ?: "").trimEnd('/')
        return "$scheme://$host${port?.let { ":$it" } ?: ""}$path"
    }

    /** Devices can't reach the Server through an address that only means "this machine". */
    fun isLoopback(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return host == "localhost" || host.endsWith(".localhost") || host == "[::1]" || host == "::1" || host.startsWith("127.")
    }
}

// ---- Heartbeat ---------------------------------------------------------------------------------------------------------

/** How often Guards tell the Server they are alive: 1 second to 1 hour, 5 minutes by default (`lib/heartbeat-limits.ts`). */
object Heartbeat {
    const val MIN_MS = 1_000L
    const val MAX_MS = 60 * 60 * 1000L
    const val DEFAULT_MS = 5 * 60 * 1000L

    enum class IntervalUnit(val ms: Long, val label: String) {
        Seconds(1_000, "Seconds"),
        Minutes(60_000, "Minutes"),
    }

    data class Split(val amount: Long, val unit: IntervalUnit)

    /** The interval as a whole number of the largest unit that divides it. */
    fun split(ms: Long): Split =
        if (ms % IntervalUnit.Minutes.ms == 0L) Split(ms / IntervalUnit.Minutes.ms, IntervalUnit.Minutes) else Split(Math.round(ms.toDouble() / IntervalUnit.Seconds.ms), IntervalUnit.Seconds)

    /** The milliseconds a typed [amount] of [unit] means, or null when it is not a number in range. */
    fun toMs(amount: String, unit: IntervalUnit): Long? {
        val n = amount.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val ms = Math.round(n * unit.ms)
        return ms.takeIf { it in MIN_MS..MAX_MS }
    }

    /** "Every 5 minutes", "Every 1 second". */
    fun describe(ms: Long): String {
        val (amount, unit) = split(ms)
        val noun = unit.name.lowercase().removeSuffix("s").let { if (amount == 1L) it else it + "s" }
        return "Every $amount $noun"
    }
}

// ---- Quick sign in -----------------------------------------------------------------------------------------------------

/** What the Dock can type with `adb shell input text` (printable ASCII); the Server checks the same (`lib/quick-sign-in.ts`). */
object QuickSignInRules {
    const val MAX_EMAIL = 254
    const val MAX_PASSWORD = 128
    private val EMAIL = Regex("^[\\x21-\\x7e]+$")
    private val PASSWORD = Regex("^[\\x20-\\x7e]+$")

    const val EMAIL_MESSAGE = "The Dock can only type an email of letters, digits and symbols from a US keyboard, with no spaces. Max 254 characters."
    const val PASSWORD_MESSAGE = "The Dock can only type letters, digits, spaces and the symbols on a US keyboard. Max 128 characters."

    fun emailOk(s: String) = s.length <= MAX_EMAIL && EMAIL.matches(s)
    fun passwordOk(s: String) = s.length <= MAX_PASSWORD && PASSWORD.matches(s)

    /** The message for a Server error code (`untypeable_email`, `untypeable_password`). */
    fun message(code: String?): String = when (code) {
        "untypeable_email" -> EMAIL_MESSAGE
        "untypeable_password" -> PASSWORD_MESSAGE
        else -> "Could not save."
    }

    /** True when saving would change something: a new, non-empty email, or any typed password. */
    fun changed(savedEmail: String?, email: String, password: String) = (email != (savedEmail ?: "") && email.isNotEmpty()) || password.isNotEmpty()

    /** The request body of a save: only what changed. */
    fun body(savedEmail: String?, email: String, password: String): JsonObject = buildJsonObject {
        if (email != (savedEmail ?: "") && email.isNotEmpty()) put("email", JsonPrimitive(email.trim()))
        if (password.isNotEmpty()) put("password", JsonPrimitive(password))
    }

    /** What the typed values break, or null when they can be saved. */
    fun problem(email: String, password: String): String? = when {
        email.isNotEmpty() && !emailOk(email.trim()) -> EMAIL_MESSAGE
        password.isNotEmpty() && !passwordOk(password) -> PASSWORD_MESSAGE
        else -> null
    }
}

// ---- Setup Wi-Fi -------------------------------------------------------------------------------------------------------

/** The rules Android applies to a network, checked as `lib/setup-wifi.ts` does, so a mistake is caught before the call. */
object WifiRules {
    enum class Security(val wire: String, val label: String) {
        Wpa("WPA", "WPA"),
        Wep("WEP", "WEP"),
        None("NONE", "Open");

        companion object {
            fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Wpa
        }
    }

    val PROBLEMS = mapOf(
        "ssid_too_long" to "A Wi-Fi name is at most 32 bytes long.",
        "password_required" to "This kind of network needs a password.",
        "password_too_short" to "That password is too short for this kind of network. WPA needs at least 8 characters.",
        "password_too_long" to "That password is too long. WPA takes at most 63 characters.",
    )

    fun message(code: String?): String = (code?.let { PROBLEMS[it] }) ?: "Could not save."

    /**
     * What is wrong with the form, or null. [password] is what was typed (empty to keep the saved one); [passwordSaved] says
     * whether the Server already holds one.
     */
    fun problem(ssid: String, security: Security, password: String, passwordSaved: Boolean): String? {
        val name = ssid.trim()
        if (name.isEmpty()) return "Enter the network's name."
        if (name.toByteArray(Charsets.UTF_8).size > 32) return PROBLEMS.getValue("ssid_too_long")
        if (security == Security.None) return null
        if (password.isEmpty()) return if (passwordSaved) null else PROBLEMS.getValue("password_required")
        return when {
            security == Security.Wpa && password.length < 8 -> PROBLEMS.getValue("password_too_short")
            security == Security.Wpa && password.length > 64 -> PROBLEMS.getValue("password_too_long")
            security == Security.Wep && password.length < 5 -> PROBLEMS.getValue("password_too_short")
            else -> null
        }
    }

    /** True when saving would change something. */
    fun changed(saved: WifiDto, ssid: String, security: Security, hidden: Boolean, password: String) =
        ssid.trim() != (saved.ssid ?: "") || security != Security.of(saved.security) || hidden != saved.hidden || password.isNotEmpty()

    /** The request body of a save: only what changed; a first save sends the whole network. */
    fun body(saved: WifiDto, ssid: String, security: Security, hidden: Boolean, password: String): JsonObject = buildJsonObject {
        val name = ssid.trim()
        if (name != (saved.ssid ?: "") || saved.ssid == null) put("ssid", JsonPrimitive(name))
        if (security != Security.of(saved.security) || saved.ssid == null) put("security", JsonPrimitive(security.wire))
        if (hidden != saved.hidden) put("hidden", JsonPrimitive(hidden))
        if (password.isNotEmpty() && security != Security.None) put("password", JsonPrimitive(password))
    }
}

// ---- Docks -------------------------------------------------------------------------------------------------------------

object DockRules {
    /** `Dock v27 · linux`: the version, then the computer's platform (spec: Versioning). Empty parts are left out. */
    fun meta(d: DockDto): String = listOfNotNull(d.version?.let { "Dock v${versionLabel(it)}" }, d.platform).joinToString(" · ")

    fun outdated(d: DockDto, serverVersion: Int) = d.version != null && d.version < serverVersion

    /** "just now", "5 min ago", "3 h ago", "2 d ago", or "never". */
    fun ago(ts: Long?, now: Long): String {
        if (ts == null) return "never"
        val s = maxOf(0L, Math.round((now - ts) / 1000.0))
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} h ago"
            else -> "${s / 86400} d ago"
        }
    }

    val UPDATE_PROBLEMS = mapOf(
        "offline" to "The Dock is offline. It updates by itself when it reconnects.",
        "up_to_date" to "Already up to date.",
        "too_old" to "This Dock is too old to update itself. Update it once by hand.",
        "removing" to "This Dock is being removed.",
        "no_bundle" to "This Server has no Dock program to hand out.",
    )

    val REMOVE_PROBLEMS = mapOf(
        "too_old" to "This Dock is too old to remove itself. Revoke it instead.",
        "already_requested" to "It is already being removed.",
    )

    val CODE_PROBLEMS = mapOf(
        "server_url_required" to "Set the Server URL first (above), so the command knows where to download the Dock from.",
        "dock_missing" to "This Server was built without the Dock program, so it has nothing to hand out.",
    )
}
