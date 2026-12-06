plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

android {
    namespace = "io.github.jsnjack.wristnav"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.jsnjack.wristnav"
        // Android 13 for Geocoder's listener API and typed intent extras.
        // Built for a Galaxy on One UI 9 (Android 17); it must keep working
        // on One UI 8.5 (Android 16), so it uses no Android 17-only APIs.
        minSdk = 33
        targetSdk = 37
        // Stamped by the Makefile from monova (-PappVersion=x.y.z); the code
        // is derived so every release installs over the previous one.
        val appVersion = (project.findProperty("appVersion") as String?)
            ?.takeIf { it.isNotBlank() && it != "0.0.0" } ?: "0.0.1"
        val (major, minor, patch) = appVersion.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        versionCode = maxOf(1, major * 1_000_000 + minor * 1_000 + patch)
        versionName = appVersion
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    // Garmin's companion SDK: talks to the watch app through Garmin Connect.
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0@aar")
    // Mapbox, OpenRouteService and Overpass responses.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
