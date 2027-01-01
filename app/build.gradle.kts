import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** Short commit identifier for build diagnostics. */
fun gitSha(): String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short=10", "HEAD") }.standardOutput.asText.get().trim()
}.getOrDefault("unknown")

// Release signing is optional so assembleDebug works on a clean checkout.
// keystore.properties (gitignored) holds storeFile/storePassword/keyAlias/keyPassword.
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasReleaseKeystore = keystoreProperties.containsKey("storeFile")

android {
    namespace = "app.x3pro"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.x3pro"
        minSdk = 29
        targetSdk = 34
        versionCode = 62
        versionName = "1.17.1"
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
        // Release signing-cert SHA-256 fingerprint (hex, colons optional).
        // Empty = integrity check inert. Set at release time from the keystore.
        buildConfigField("String", "RELEASE_SIG_SHA256", "\"\"")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    testOptions {
        // Headless unit tests (see app/src/test) exercise JVM-runnable logic
        // (wire framing, channel handlers) against Android classes like
        // Process/Log whose stubs throw by default; return defaults instead so
        // those calls are harmless no-ops.
        unitTests.isReturnDefaultValues = true
    }

    signingConfigs {
        // Committed on purpose (see .gitignore) so every debug build --
        // local, CI, anyone's machine -- signs with the same key. Without
        // this, each environment's auto-generated ~/.android/debug.keystore
        // differs, so swapping a locally-built APK for a CI-built one (or
        // vice versa) fails to install with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Personal app, no release keystore on hand: sign with the shared
            // debug key so release APKs install over existing debug builds.
            // Add keystore.properties (gitignored) to switch to a real key.
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")

    // Jetpack Compose (phone-app UI). Kotlin 1.9.24 -> compiler ext 1.5.14.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")

    // Radio and Quran audio streaming (HLS + progressive over HTTP). Plain
    // MediaCodec (as the AA path uses) can't demux those formats; ExoPlayer can.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // MapLibre (stage 2): destination pick via Nominatim + Valhalla route
    // preview on the car map. 10.3.7 is the last line compatible with
    // compileSdk 34 / AGP 8.5.2 / Kotlin 1.9.24. Turn-by-turn is stage 3,
    // not started. Isolated: if it fails on the VirtualDisplay, remove this
    // dep + map/ package + MAP mode.
    implementation("org.maplibre.gl:android-sdk:10.3.7")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.11.0")
    // Real org.json for JVM unit tests (android.jar's stub returns defaults).
    testImplementation("org.json:json:20240303")
}
