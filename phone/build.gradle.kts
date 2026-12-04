import java.util.Properties

plugins {
    id("com.android.application")
}

// The one place the app's version is written: "1.2.3" there is version code 10203 here.
val appVersion = rootProject.file("version.txt").readLines().first().trim()
val appVersionCode = appVersion.split('.').map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }

/*
 * A release must be signed with the owner's key, which is never kept in the
 * project. Where it is and its password come from the environment, so that a
 * password manager can hand the password to the one command that needs it
 * and it is never written to a file:
 *
 *   BF_KEYSTORE            the key file, C:/somewhere/safe/baandwidthfarms.jks
 *   BF_KEYSTORE_PASSWORD   its password
 *   BF_KEY_ALIAS           the key's name in it; "baandwidthfarms" if not given
 *   BF_KEY_PASSWORD        the key's own password; the file's if not given
 *
 * Or, the older way, from keystore.properties (not tracked), which is not
 * read at all when the environment names a key:
 *
 *   storeFile=C:/somewhere/safe/baandwidthfarms.jks
 *   storePassword=...
 *   keyAlias=baandwidthfarms
 *   keyPassword=...
 *
 * Without either only the debug build can be made.
 */
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply {
    if (keystoreFile.exists()) {
        keystoreFile.inputStream().use { load(it) }
    }
}
fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

// One route or the other, never a mixture: a key named in the environment takes nothing from the file.
val fromEnv = env("BF_KEYSTORE") != null && env("BF_KEYSTORE_PASSWORD") != null
val signStore = if (fromEnv) env("BF_KEYSTORE") else keystore.getProperty("storeFile")
val signStorePassword = if (fromEnv) env("BF_KEYSTORE_PASSWORD") else keystore.getProperty("storePassword")
val signAlias = (if (fromEnv) env("BF_KEY_ALIAS") else keystore.getProperty("keyAlias")) ?: "baandwidthfarms"
val signKeyPassword = (if (fromEnv) env("BF_KEY_PASSWORD") else keystore.getProperty("keyPassword")) ?: signStorePassword
val canSign = signStore != null && signStorePassword != null

android {
    namespace = "com.lowpoplabs.baandwidthfarms"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lowpoplabs.baandwidthfarms"
        minSdk = 31
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        ndk {
            // The pet is also built for 32-bit watches; a phone does not carry that copy.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        if (canSign) {
            create("release") {
                storeFile = file(signStore!!)
                storePassword = signStorePassword
                keyAlias = signAlias
                keyPassword = signKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            /*
             * The test build is an app of its own, "Baandwidth Farms test", with
             * its own pet. Android will not put a build signed with one key over
             * a build signed with another, so without this a test build could
             * only replace the release by uninstalling it, which ends the pet.
             */
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            manifestPlaceholders["appLabel"] = "Baandwidth Farms test"
        }
        release {
            manifestPlaceholders["appLabel"] = "Baandwidth Farms"
            // Left as written: the app is small, and the C code is called by name.
            isMinifyEnabled = false
            if (canSign) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":pet"))
    // Google's library for Android's own link between a phone and its Wear OS watch: the watch asks
    // how the pet looks and the phone answers (WatchLink.kt). It is not open source.
    debugImplementation("com.google.android.gms:play-services-wearable:20.0.1")
}
