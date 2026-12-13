package me.sandstorm.ruthless.core.rules

import me.sandstorm.ruthless.core.model.Timeout

/** What a device's timeout (schema/openapi.yaml, `Timeout`) means at a moment. */
sealed interface TimeoutPhase {
    data object Off : TimeoutPhase

    /** It is on its way: the device says so until [locksAt]. */
    data class Warning(val id: String, val locksAt: Long, val endsAt: Long?) : TimeoutPhase

    /** The device is locked, until [endsAt] or, when null, until it is ended. */
    data class Locked(val id: String, val endsAt: Long?) : TimeoutPhase

    /** When the phase changes by itself, or null when only the Server or the PIN changes it. */
    val nextChangeAt: Long?
        get() = when (this) {
            Off -> null
            is Warning -> locksAt
            is Locked -> endsAt
        }
}

/** [dismissed] is the id of a timeout the PIN ended on this device: the bundle may still carry it until the Server hears. */
fun timeoutPhase(timeout: Timeout?, dismissed: String?, now: Long): TimeoutPhase = when {
    timeout == null || timeout.id == dismissed -> TimeoutPhase.Off
    timeout.endsAt != null && now >= timeout.endsAt -> TimeoutPhase.Off
    now < timeout.startsAt -> TimeoutPhase.Warning(timeout.id, timeout.startsAt, timeout.endsAt)
    else -> TimeoutPhase.Locked(timeout.id, timeout.endsAt)
}
