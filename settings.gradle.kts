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
// wear: the Wear OS watch app, on the same pet.
include(":pet")
include(":phone")
include(":wear")
