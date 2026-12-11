package me.sandstorm.ruthless.admin

import me.sandstorm.ruthless.core.VersionName

/** How a build code is shown: 1, 1-79, 0-77 (`schema/RELEASES`, built in). Comparisons use the code, never this. */
fun versionLabel(code: Int): String = VersionName.of(code, BuildConfig.RELEASES)
