import java.util.Properties

plugins {
    id("com.android.application")
}

// The one place the app's version is written: "1.2.3" there is version code 10203 here.
val appVersion = rootProject.file("version.txt").readLines().first().trim()
val appVersionCode = appVersion.split('.').map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }

/*
 * A release must be signed with the owner's key, which is never kept in the
 * project. keystore.properties (not tracked) says where it is:
 *
 *   storeFile=C:/somewhere/safe/baandwidthfarms.jks
 *   storePassword=...
 *   keyAlias=baandwidthfarms
 *   keyPassword=...
 *
 * Without that file only the debug build can be made.
 */
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply {
    if (keystoreFile.exists()) {
        keystoreFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.lowpoplabs.baandwidthfarms"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lowpoplabs.baandwidthfarms"
        minSdk = 31
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Left as written: the app is small, and the C code is called by name.
            isMinifyEnabled = false
            if (keystoreFile.exists()) {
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
}
