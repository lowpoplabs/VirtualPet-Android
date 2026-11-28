plugins {
    id("com.android.application")
}

// The same version as the phone app: "1.2.3" in version.txt is version code 10203.
val appVersion = rootProject.file("version.txt").readLines().first().trim()
val appVersionCode = appVersion.split('.').map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }

/*
 * Baandwidth Farms for Wear OS: a window onto the phone's pet. The phone
 * listens and keeps the pet; the watch draws it with the same shared code
 * (the pet module) and holds no pet of its own. Only the debug build is
 * made; signing a release comes with the first release, as in the phone
 * module.
 */
android {
    namespace = "com.lowpoplabs.baandwidthfarms.wear"
    compileSdk = 37

    defaultConfig {
        // The phone app's own name: Android lets a watch app and a phone app speak to each other only under one name.
        applicationId = "com.lowpoplabs.baandwidthfarms"
        minSdk = 31         // as the pet module; in practice Wear OS 4 (Android 13) and later
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        ndk {
            // Many watches still run 32-bit programs; newer ones 64-bit; the emulator on a PC.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        debug {
            // An app of its own beside any release, and in the test realm: see the phone module.
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            manifestPlaceholders["appLabel"] = "Baandwidth Farms test"
        }
        release {
            manifestPlaceholders["appLabel"] = "Baandwidth Farms"
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":pet"))
    // Google's library for Android's own link between a watch and its phone (see the phone module).
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    // The pet's tile, beside the watch face (PetTile.kt). These three are open source (AndroidX).
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.concurrent:concurrent-futures:1.3.0")
}
