plugins {
    id("com.android.library")
}

android {
    namespace = "com.lowpoplabs.baandwidthfarms.pet"
    compileSdk = 37
    // Named so that every build uses the same compiler. Gradle fetches it if it is missing.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 31         // Android 12: the first with BLUETOOTH_SCAN and "never for location"
        ndk {
            // Phones, the emulator on a PC, and Wear OS watches, many of which still run
            // 32-bit programs. Each app takes only the ones it needs (its own abiFilters).
            abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
