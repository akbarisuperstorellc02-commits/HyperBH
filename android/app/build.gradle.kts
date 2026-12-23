import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val localAapt2 = File("/data/user/0/com.agy/files/usr/bin/aapt2")
if (localAapt2.exists()) {
    project.extensions.extraProperties.set("android.aapt2FromMavenOverride", localAapt2.absolutePath)
}

val upstreamVersionFile = rootProject.file("../upstream/UPSTREAM_VERSION.json")
val upstreamCommitSha: String = if (upstreamVersionFile.exists()) {
    Regex("\"commit\"\\s*:\\s*\"([^\"]+)\"")
        .find(upstreamVersionFile.readText())
        ?.groupValues
        ?.getOrNull(1)
        ?.take(12)
        ?: "local"
} else {
    "local"
}

android {
    namespace = "com.hyperstream.downloadmanager"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hyperstream.downloadmanager"
        minSdk = 28
        targetSdk = 35
        versionCode = 66
        versionName = "1.0"
        buildConfigField("String", "UPSTREAM_COMMIT", "\"$upstreamCommitSha\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Release signing material must never be committed to source control.
    // Configure these environment variables in CI/local build environments:
    // BH_KEYSTORE_PATH, BH_KEYSTORE_PASSWORD, BH_KEY_ALIAS, BH_KEY_PASSWORD.
    val keystorePath = System.getenv("BH_KEYSTORE_PATH")
    val keystorePassword = System.getenv("BH_KEYSTORE_PASSWORD")
    val keyAliasValue = System.getenv("BH_KEY_ALIAS")
    val keyPasswordValue = System.getenv("BH_KEY_PASSWORD")
    val hasReleaseSigning = listOf(keystorePath, keystorePassword, keyAliasValue, keyPasswordValue)
        .all { !it.isNullOrBlank() } && File(keystorePath!!).isFile

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Debug signing is only a development fallback. Production CI must provide BH_* secrets.
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    debugImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Android/Bionic yt-dlp runtime (Chaquopy + CPython 3.13). Maven Central release.
    // The yt-dlp Python wheel itself is independently updateable from inside HyperBH.
    implementation("dev.ffmpegkit-maintained:yt-dlp-android:2.0.2")

    // Independent Android ARM64 aria2 executable package (GPL-3.0).
    implementation("io.github.deniscerri:ytdlnis_packages.aria2c:3.1.0") {
        // This AAR contributes only the packaged native aria2 executable. Its
        // published UI/Kotlin transitive dependencies are not used by HyperBH.
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
        exclude(group = "androidx.core", module = "core-ktx")
        exclude(group = "androidx.appcompat", module = "appcompat")
        exclude(group = "com.google.android.material", module = "material")
    }

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
