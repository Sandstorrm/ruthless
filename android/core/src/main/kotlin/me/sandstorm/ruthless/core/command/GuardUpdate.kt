package me.sandstorm.ruthless.core.command

import me.sandstorm.ruthless.core.model.UpdateGuardParams

/** What a Guard decides about an `update_guard` command before and after it downloads the APK. */
object GuardUpdate {
    /** Null when [params] asks for something newer than [current]. Otherwise why the command is turned down. */
    fun refusal(current: Int, params: UpdateGuardParams): String? =
        if (params.version <= current) "Already on version $current, which is not older than ${params.version}." else null

    /** Null when a download of [size] bytes with SHA-256 [sha256] is the APK [params] promised. */
    fun mismatch(params: UpdateGuardParams, size: Long, sha256: String): String? = when {
        size != params.bytes -> "The download is $size bytes, not the ${params.bytes} the server promised."
        !sha256.equals(params.sha256, ignoreCase = true) -> "The download does not match the checksum the server gave. Nothing was installed."
        else -> null
    }
}
