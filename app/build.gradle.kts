plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.nexusui.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexusui.launcher"
        minSdk = 26
        targetSdk = 35
        // CI sets GITHUB_RUN_NUMBER, so every published build has a higher versionCode (used by the updater).
        // The public release build (publish.yml) sets NEXUSUI_VERSION_CODE to the version of the build it republishes.
        val run = (System.getenv("NEXUSUI_VERSION_CODE") ?: System.getenv("GITHUB_RUN_NUMBER"))?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "1.0.$run"

        // Head units are ARM: leave out MapLibre's x86 / x86_64 native libraries (~27 MB uncompressed).
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }

        // No Google API key is built in: each user can add their own in Settings → Navigation (stored on the device).

        // Where updates come from. Public builds: the public NexusUI repository's releases. The owner's own builds
        // (CI on every merge) carry a read-only GitHub token (secret DEV_UPDATE_TOKEN) and update from this private
        // repository's "latest" release instead. Never set it for a build that is published.
        val devToken = System.getenv("NEXUSUI_DEV_UPDATE_TOKEN")?.trim().orEmpty()
        buildConfigField("String", "UPDATE_TOKEN", "\"$devToken\"")
        buildConfigField("String", "UPDATE_REPO", if (devToken.isEmpty()) "\"iamfercatapang/NexusUI\"" else "\"iamfercatapang/AHU-TLauncher\"")
    }

    // Release key comes from CI secrets (see README). Local builds fall back to the debug key.
    val keystorePath = System.getenv("TLAUNCHER_KEYSTORE")
    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("TLAUNCHER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TLAUNCHER_KEY_ALIAS")
                keyPassword = System.getenv("TLAUNCHER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = false }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    // Installs the baseline profile (src/main/baseline-prof.txt) on sideloaded installs too.
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.maplibre.gl:android-sdk:13.7.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20") // fallback for GPUs without OpenGL ES 3
    implementation("io.coil-kt:coil-compose:2.7.0")
    // 3D car in the car panel: Filament renderer + glTF loader (needs OpenGL ES 3; photos otherwise).
    // 1.75.1 is the newest that builds with compileSdk 35 (1.76+ need compileSdk 37 and a newer AGP).
    implementation("com.google.android.filament:filament-android:1.75.1")
    implementation("com.google.android.filament:gltfio-android:1.75.1")
    implementation("com.google.android.filament:filament-utils-android:1.75.1")
    // Shuffle / repeat on other apps' media sessions (MediaControllerCompat).
    implementation("androidx.media:media:1.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // real org.json for parser tests (Android's is a stub in unit tests)
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
