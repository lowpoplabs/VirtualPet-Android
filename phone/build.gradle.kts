plugins {
    id("com.android.application")
}

// The one place the app's version is written.
val appVersion = rootProject.file("version.txt").readLines().first().trim()

android {
    namespace = "com.lowpoplabs.baandwidthfarms"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lowpoplabs.baandwidthfarms"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = appVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":pet"))
}
