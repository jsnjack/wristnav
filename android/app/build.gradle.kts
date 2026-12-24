// make screenshots passes -Pscreenshots=DIR: the screenshot tests then run alone and write there.
val screenshotDir = (findProperty("screenshots") as String?)?.takeIf { it.isNotBlank() }
// and -Pmaps=DIR: where they keep the map views that scripts/phone-maps.mjs renders.
val mapsDir = (findProperty("maps") as String?)?.takeIf { it.isNotBlank() }
val liveRoutesReport = (findProperty("liveRoutes") as String?)?.takeIf { it.isNotBlank() }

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
        val sourceId = project.findProperty("sourceId")?.toString()?.takeIf { it.matches(Regex("[0-9a-f]{10}")) } ?: "local"
        buildConfigField("String", "SOURCE_ID", "\"$sourceId\"")
        // MapLibre's native map renderer is 8 MB per ABI; the app is for arm64 phones.
        ndk { abiFilters += "arm64-v8a" }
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

    testOptions {
        unitTests {
            // Robolectric renders the screenshot tests with the app's resources.
            isIncludeAndroidResources = true
            all { test ->
                if (screenshotDir != null) {
                    test.filter.includeTestsMatching("io.github.jsnjack.wristnav.screenshots.*")
                    test.systemProperty("wristnav.screenshots", screenshotDir)
                    mapsDir?.let { test.systemProperty("wristnav.maps", it) }
                    test.systemProperty("roborazzi.test.record", "true")
                    // Render every time, also when the PNGs were deleted.
                    test.outputs.upToDateWhen { false }
                } else if (liveRoutesReport != null) {
                    // make route-check: the live routing servers, not part of make check.
                    test.filter.includeTestsMatching("io.github.jsnjack.wristnav.live.*")
                    test.systemProperty("wristnav.liveRoutes", liveRoutesReport)
                    test.outputs.upToDateWhen { false }
                } else {
                    test.exclude("io/github/jsnjack/wristnav/screenshots/**")
                    test.exclude("io/github/jsnjack/wristnav/live/**")
                }
            }
        }
    }
}

// Every resolved library, direct or transitive, must match gradle.lockfile,
// so a build cannot use a version nobody reviewed; `make lock` writes it.
// Strict: a configuration missing from the lockfile fails the build too.
dependencyLocking {
    lockAllConfigurations()
    lockMode.set(LockMode.STRICT)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    // Garmin's companion SDK: talks to the watch app through Garmin Connect.
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0@aar")
    // The street map: OpenFreeMap's vector tiles drawn with MapLibre (no key).
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    // Valhalla, OSRM, Photon and Overpass responses.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    // The screenshot tests (make screenshots) render Compose on the JVM.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // The empty activity the compose test rule hosts its content in; Robolectric
    // reads it from the debug manifest. Release builds do not include it.
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
}
