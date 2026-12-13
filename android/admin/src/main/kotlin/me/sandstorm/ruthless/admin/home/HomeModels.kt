package me.sandstorm.ruthless.admin.home

import java.net.URLEncoder
import kotlinx.serialization.Serializable
import me.sandstorm.ruthless.admin.device.UserCard

/** The device the Server pairs with a tablet (`TabletCard.known` in `server/src/lib/dock-tablets.ts`), for "set up again". */
@Serializable
data class KnownDevice(val id: String, val name: String, val userId: String)

/** A tablet a Dock can see (`TabletCard` in `lib/dock-tablets.ts`). [state] and [need] are the Server's words; see [TabletNeed]. */
@Serializable
data class TabletCard(
    val dockId: String,
    val serial: String,
    val adbSerial: String = "",
    val state: String = "device",
    /** The name the tablet gives itself (Device name in its Settings). */
    val name: String? = null,
    val model: String? = null,
    val androidVersion: String? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val accounts: Int? = null,
    /** The type of each signed-in account (`com.google`), never the names. */
    val accountTypes: List<String>? = null,
    val guardVersion: Int? = null,
    /** What the Dock is doing to it right now, while a setup runs. */
    val busy: String? = null,
    /** What a person still has to do on the device because the Dock could not, in words. */
    val notice: String? = null,
    val need: String = "offline",
    val known: KnownDevice? = null,
    val firstSeenAt: Long = 0,
) {
    val needKind: TabletNeed get() = TabletNeed.of(need)

    /** What the tablet calls itself, else its model, else its serial. */
    val displayName: String get() = name ?: model ?: serial

    /** A Guard that is Device Owner but paired with nobody is not "set up" yet from the Server's side. */
    val unpaired: Boolean get() = needKind == TabletNeed.SetUp && known == null

    /** The setup dialog can start from here: a new or wiped tablet, or one with a Guard that only needs pairing. */
    val startable: Boolean get() = needKind.canSetUp || unpaired

    /** Docked: paired to a device, answering over ADB and charging (the same test as the Docked chip). */
    val docked: Boolean get() = state == "device" && charging == true && known != null

    /** The Guard is on it and the Dock needs a hand with it: that outranks "Set up". */
    val stuck: Boolean get() = notice != null && needKind == TabletNeed.SetUp

    /** Home keeps showing a tablet until it is paired; only one that is set up, paired and needs nothing is left to its User's card. */
    val showOnHome: Boolean get() = !(needKind == TabletNeed.SetUp && known != null) || notice != null
}

/** A paired Dock (`DockCard` in `lib/panel.ts`). Times are epoch ms. */
@Serializable
data class DockCard(
    val id: String,
    val name: String,
    val platform: String? = null,
    val hostname: String? = null,
    /** The repo version it reports; null before its first report. */
    val version: Int? = null,
    val adbVersion: String? = null,
    val adbSource: String? = null,
    val pairedAt: Long = 0,
    val lastSeenAt: Long? = null,
    val online: Boolean = false,
    val removalRequestedAt: Long? = null,
    val tablets: List<TabletCard> = emptyList(),
)

/** `GET /api/admin/docks`. */
@Serializable
data class DocksPayload(val docks: List<DockCard> = emptyList(), val serverVersion: Int? = null)

/** One row of `GET /api/admin/docks/:id/commands`. [status] is `pending` until the Dock answers. */
@Serializable
data class DockCommand(val id: String, val status: String, val detail: String? = null)

@Serializable
data class DockCommands(val commands: List<DockCommand> = emptyList())

/** `POST /api/admin/docks/:id/refresh`. */
@Serializable
data class RefreshResult(val refreshed: Boolean = false)

/** `POST /api/admin/docks/codes`: the one-time code, the commands that carry it and the setup link (`DockCodeDto` has the same shape). */
@Serializable
data class DockCode(val code: String, val expiresAt: Long, val run: String, val install: String, val macRun: String? = null, val link: String? = null)

/** `POST /api/admin/logs/flags/dismiss`. */
@Serializable
data class DismissResult(val dismissed: Int = 0)

enum class ChipTone { Info, Warn, Bad, Ok }

/** What a tablet that a Dock can see needs next (`lib/dock-need.ts`). The Server decides; the app only words it. */
enum class TabletNeed(val wire: String, val label: String, val tone: ChipTone, val pulse: Boolean = false) {
    New("new", "Plugged in", ChipTone.Info, pulse = true),
    Reprovision("reprovision", "Set up again", ChipTone.Info),
    Allow("allow", "Allow USB debugging", ChipTone.Warn),
    Accounts("accounts", "Accounts to clear", ChipTone.Warn),
    ForeignOwner("foreign_owner", "Factory reset needed", ChipTone.Bad),
    NoDebugging("no_debugging", "USB debugging off", ChipTone.Warn),
    AdbBlocked("adb_blocked", "adb can't see it", ChipTone.Warn),
    Offline("offline", "Not answering", ChipTone.Warn),
    Busy("busy", "Setting up", ChipTone.Info),
    SetUp("set_up", "Set up", ChipTone.Ok);

    /** The needs that a setup can start from. */
    val canSetUp: Boolean get() = this == New || this == Reprovision

    companion object {
        fun of(wire: String): TabletNeed = entries.firstOrNull { it.wire == wire } ?: Offline
    }
}

/** The words the panel shows for each need. */
private val NEED_TEXT = mapOf(
    TabletNeed.Allow to "Waiting for you to allow USB debugging on the device's screen.",
    TabletNeed.NoDebugging to "Plugged in, but USB debugging is off. Turn it on in Settings → Developer options, then unplug and replug the device.",
    TabletNeed.AdbBlocked to "Plugged in with USB debugging on, but the Dock's adb cannot see it. Another adb server on the Dock's computer may hold it: run adb kill-server there, then unplug and replug the device.",
    TabletNeed.Offline to "The device is attached but not answering. Unplug it and plug it in again.",
    TabletNeed.Busy to "Setting up.",
    TabletNeed.SetUp to "The Guard is already set up here.",
    TabletNeed.ForeignOwner to "Another app is already Device Owner. A factory reset is needed.",
    TabletNeed.Accounts to "Accounts are signed in. Remove them (or factory reset) so the Guard can become Device Owner.",
    TabletNeed.Reprovision to "Known to the Server, but the Guard is gone. Set it up again.",
    TabletNeed.New to "A new device. Ready to set up.",
)

private val ACCOUNT_NAMES = mapOf(
    "com.google" to "Google",
    "com.facebook.auth.login" to "Facebook",
    "com.osp.app.signin" to "Samsung",
    "com.microsoft.workaccount" to "Microsoft",
    "com.android.exchange" to "Exchange",
    "com.whatsapp" to "WhatsApp",
)

/** Account types that Settings > Accounts lists. Any other type may be an account an app keeps for itself, which Settings hides. */
private val LISTED_IN_SETTINGS = setOf("com.google", "com.osp.app.signin", "com.microsoft.workaccount", "com.android.exchange")

/** The sentence for a tablet's need. For `accounts` it says which kinds of account are signed in, and where to look for the hidden ones. */
fun needText(need: TabletNeed, accountTypes: List<String>? = null): String {
    if (need != TabletNeed.Accounts || accountTypes.isNullOrEmpty()) return NEED_TEXT.getValue(need)
    val names = accountTypes.map { ACCOUNT_NAMES[it] ?: it }.distinct()
    val hidden = accountTypes.any { it !in LISTED_IN_SETTINGS }
    val single = names.size == 1 && accountTypes.size == 1
    return "${names.joinToString(", ")} ${if (single) "account is" else "accounts are"} signed in. Remove ${if (accountTypes.size == 1) "it" else "them"} in Settings > Accounts, or factory reset, so the Guard can become Device Owner." +
        if (hidden) " Settings hides an account whose app is switched off (some devices leave Facebook that way). Switch that app on in Settings > Apps, remove the account, then refresh. A factory reset also clears it." else ""
}

/** Every tablet on a Dock that Home still shows, with the Dock it came from. */
data class TabletOnHome(val dock: DockCard, val tablet: TabletCard)

fun tabletsOnHome(docks: List<DockCard>): List<TabletOnHome> = docks.flatMap { d -> d.tablets.filter { it.showOnHome }.map { TabletOnHome(d, it) } }

/** How many devices are docked: tablets that are paired, answering and charging on a Dock that is online. */
fun dockedCount(docks: List<DockCard>): Int = docks.filter { it.online }.flatMap { it.tablets }.filter { it.docked }.map { it.serial }.toSet().size

/** The Home stat for Docks: the number and its label, as the panel words them. */
data class DockStat(val count: Int, val label: String, val bad: Boolean)

fun dockStat(docks: List<DockCard>): DockStat {
    val online = docks.count { it.online }
    val docked = dockedCount(docks)
    val label = when {
        docks.isEmpty() -> "No Dock yet"
        online == 0 -> if (docks.size == 1) "Dock offline" else "Docks offline"
        docked == 1 -> "device docked"
        else -> "devices docked"
    }
    return DockStat(docked, label, bad = docks.isNotEmpty() && online == 0)
}

/** A Dock's state on one line: "storm: online, version 65". */
fun dockLine(d: DockCard): String = "${d.name}: ${if (d.online) "online" else "offline"}${d.version?.let { ", version $it" } ?: ""}"

/** A tablet's facts on one line, joined with the middle dot like the panel. */
fun tabletMeta(t: TabletCard, dockName: String?): String = listOfNotNull(
    t.androidVersion?.let { "Android $it" },
    t.batteryPercent?.let { "$it%${if (t.charging == true) " charging" else ""}" },
    t.known?.let { "Known as ${it.name}" },
    dockName?.let { "Seen by $it" },
).joinToString(" · ")

/** The path of a tablet's setup or pair endpoint. The serial is escaped like `encodeURIComponent`. */
fun tabletPath(t: TabletCard, action: String): String = "/api/admin/docks/${t.dockId}/tablets/${encodeSegment(t.serial)}/$action"

fun encodeSegment(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** The Home page's data: users (with their devices), Docks (with tablets), and whether the Server URL is set (adding a Dock needs it). */
data class HomeData(val users: List<UserCard>, val docks: List<DockCard>, val serverUrlSet: Boolean)

/** The Users a tablet can be set up for. */
data class UserChoice(val id: String, val name: String, val devices: List<Pair<String, String>>)

fun userChoices(users: List<UserCard>): List<UserChoice> = users.map { u -> UserChoice(u.id, u.name, u.devices.map { it.id to it.name }) }

/** Devices of [user] that a setup with "Replace it" removes: the tablet's own device when it is among them, else all of them. */
fun replaceIds(user: UserChoice?, known: KnownDevice?): List<String> {
    val existing = user?.devices.orEmpty()
    return if (known != null && existing.any { it.first == known.id }) listOf(known.id) else existing.map { it.first }
}
