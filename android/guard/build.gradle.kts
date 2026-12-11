import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

// One whole number for the entire repo, in schema/VERSION.
val repoVersion = File(rootDir.parentFile, "schema/VERSION").readText().trim().toInt()
// The releases (schema/RELEASES) as "1:78,2:85", for the name the app shows (core VersionName).
val releases = File(rootDir.parentFile, "schema/RELEASES").readLines().map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }.joinToString(",") { it.split(Regex("\\s+")).joinToString(":") }

android {
    namespace = "me.sandstorm.ruthless.guard"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "me.sandstorm.ruthless.guard"
        minSdk = 36
        targetSdk = 37
        versionCode = repoVersion
        versionName = repoVersion.toString()
        buildConfigField("int", "REPO_VERSION", repoVersion.toString())
        buildConfigField("String", "RELEASES", "\"$releases\"")
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3) // Material 3 Expressive for the PIN panel.
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.okhttp) // The live channel (WebSocket).
    implementation(libs.camerax.camera2) // The pairing QR scanner.
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    testImplementation(libs.junit)
}
