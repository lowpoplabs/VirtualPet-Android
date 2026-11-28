plugins {
    id("com.android.application")
}

// The same version as the phone app: "1.2.3" in version.txt is version code 10203.
val appVersion = rootProject.file("version.txt").readLines().first().trim()
val appVersionCode = appVersion.split('.').map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }

/*
 * Baandwidth Farms for Wear OS: a watch app of its own, on the same pet as
 * the phone app (the pet module). It is a skeleton so far: it shows the pet,
 * and does not listen yet. Only the debug build is made; signing a release
 * comes with the first release, as in the phone module.
 */
android {
    namespace = "com.lowpoplabs.baandwidthfarms.wear"
    compileSdk = 37

    defaultConfig {
        // The phone app's own name: a watch and a phone are different devices, and each holds its own pet.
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
    implementation(project(":listen"))
}
