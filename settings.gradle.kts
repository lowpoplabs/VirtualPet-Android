pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "BaandwidthFarms"
// pet: the shared C core from VirtualPet/app, built with the NDK. phone: the phone app.
// They are apart so that a watch app can use the same pet later.
include(":pet")
include(":phone")
