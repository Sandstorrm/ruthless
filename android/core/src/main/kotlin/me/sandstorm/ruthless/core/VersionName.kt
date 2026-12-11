package me.sandstorm.ruthless.core

/**
 * The name of a build (spec: Versioning). The build code (`schema/VERSION`, Android's `versionCode`) only ever goes up and is
 * what every comparison uses; the name is how it is shown: "1" for the build a release was cut at, "1-79" for later builds,
 * "0-77" before the first release. The same rules as `server/src/lib/version-name.ts` and `dock/src/version-name.ts`, checked
 * against `schema/testvectors/version-name.json`.
 */
object VersionName {
    data class Release(val release: Int, val code: Int)

    /** The compact form, "1:78,2:85" (the builds get it from `schema/RELEASES`). Entries that do not read are skipped. */
    fun parse(text: String): List<Release> = text.split(",").mapNotNull { part ->
        val pair = part.split(":")
        if (pair.size != 2) return@mapNotNull null
        val release = pair[0].trim().toIntOrNull() ?: return@mapNotNull null
        val code = pair[1].trim().toIntOrNull() ?: return@mapNotNull null
        if (release < 0 || code < 0) null else Release(release, code)
    }

    fun of(code: Int, releases: List<Release>): String {
        val latest = releases.filter { it.code <= code }.maxByOrNull { it.code } ?: return "0-$code"
        return if (latest.code == code) latest.release.toString() else "${latest.release}-$code"
    }

    /** [of] with the releases in their compact form. */
    fun of(code: Int, releases: String): String = of(code, parse(releases))
}
