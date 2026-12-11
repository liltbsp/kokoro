// Bump this for each version. CI appends the build number (0.2.0-b7) and uses it for versionCode.
val baseVersion = "0.10.0"
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.themerchdept.kokoro"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.themerchdept.kokoro"
        minSdk = 30
        targetSdk = 35
        versionCode = 200 + (buildNumber ?: 0)
        versionName = if (buildNumber != null) "$baseVersion-b$buildNumber" else baseVersion
    }

    // CI signs with the KOKORO key (GitHub secrets) so Obtainium updates install cleanly.
    // Local builds without those env vars fall back to the debug key.
    val keystorePath: String? = System.getenv("KOKORO_KEYSTORE")
    signingConfigs {
        create("kokoro") {
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KOKORO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KOKORO_KEY_ALIAS")
                keyPassword = System.getenv("KOKORO_KEY_PASSWORD")
            }
        }
    }

    // One codebase, three apps: KOKORO (the launcher), KOKOMANAGER (the AYN-button panel) and KOKOBOARD
    // (keyboard + trackpad). Each flavor has its own manifest under src/<flavor>/.
    flavorDimensions += "app"
    productFlavors {
        create("kokoro") { dimension = "app"; applicationId = "com.themerchdept.kokoro" }
        create("manager") { dimension = "app"; applicationId = "com.themerchdept.kokomanager" }
        create("board") { dimension = "app"; applicationId = "com.themerchdept.kokoboard" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null) signingConfigs.getByName("kokoro") else signingConfigs.getByName("debug")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
