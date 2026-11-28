plugins {
    id("com.android.library")
}

/*
 * The pet's ears: the service that listens for Bluetooth and Wi-Fi, what
 * turns Android's reports into what the pet asks for, and what starts it
 * again after a restart. The phone app and the watch app both use it. Each
 * app names the service, the receiver and the permissions in its own
 * manifest, so that what an app may do is written in that app.
 */
android {
    namespace = "com.lowpoplabs.baandwidthfarms.listen"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":pet"))
}
