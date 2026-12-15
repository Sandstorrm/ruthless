package me.sandstorm.ruthless.admin.pairing

import kotlinx.serialization.Serializable

/** `POST /api/admin/users/:id/pairing-tokens`. The token is shown once and never stored in plain text by the Server. */
@Serializable
internal data class PairingToken(val pairingToken: String, val expiresAt: Long)

/** A device in `GET /api/admin/devices` (only what the dialog needs to spot the one that paired). */
@Serializable
internal data class DeviceRef(val id: String, val userId: String, val name: String)

@Serializable
internal data class DeviceRefs(val devices: List<DeviceRef> = emptyList())

/** `GET /api/admin/settings/server-url`. [serverUrl] is null until one is saved; [serverUrls] is the whole list, in order, and [serverKey] the Server's public key. */
@Serializable
internal data class ServerUrlSetting(val serverUrl: String? = null, val serverUrls: List<String> = emptyList(), val serverKey: String? = null) {
    /** The first address, which the QR code's `server` carries. */
    val primary: String? get() = serverUrl?.takeIf { it.isNotBlank() } ?: serverUrls.firstOrNull()
}

/** `POST /api/admin/setup-qr`: the setup wizard code's text, and whether it carries a saved Wi-Fi. */
@Serializable
internal data class SetupQr(val payload: String, val wifi: Boolean = false)

/** The device a tablet's serial is already paired with. */
@Serializable
internal data class KnownDevice(val id: String, val name: String, val userId: String)

/** A tablet a Dock sees (`TabletCard` in `server/src/lib/dock-tablets.ts`). */
@Serializable
internal data class Tablet(
    val dockId: String,
    val serial: String,
    val name: String? = null,
    val model: String? = null,
    val androidVersion: String? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val accountTypes: List<String>? = null,
    val notice: String? = null,
    val busy: String? = null,
    val need: String,
    val known: KnownDevice? = null,
)

/** A Dock in `GET /api/admin/docks`. */
@Serializable
internal data class DockInfo(val id: String, val name: String = "", val online: Boolean = false, val tablets: List<Tablet> = emptyList())

@Serializable
internal data class DockInfos(val docks: List<DockInfo> = emptyList())

/** What the tablet calls itself, else its model, else its serial (`tabletName` in `docks-ui.tsx`). */
internal fun Tablet.displayName(): String = name ?: model ?: serial

/** The tablets of Docks that are online and that no device is paired with yet. */
internal fun unpairedTablets(docks: List<DockInfo>): List<Tablet> = docks.filter { it.online }.flatMap { it.tablets }.filter { it.known == null }
