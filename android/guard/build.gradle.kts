import java.io.File
import java.util.Properties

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

// The release key (spec: Versioning, plan step 25). The keystore and its passwords stay out of the repo: a properties file with
// storeFile, storePassword, keyAlias and keyPassword, found through RUTHLESS_SIGNING_PROPERTIES or at .signing/release.properties in the repo (ignored by git and Docker).
// Without it the release build is not made (debug builds do not need it).
val signingProps = Properties()
val signingFile = System.getenv("RUTHLESS_SIGNING_PROPERTIES")?.let { File(it) }
    ?: File(rootDir.parentFile, ".signing/release.properties")
if (signingFile.isFile) signingFile.inputStream().use { signingProps.load(it) }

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
    signingConfigs {
        if (signingProps.containsKey("storeFile")) {
            create("release") {
                storeFile = File(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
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
