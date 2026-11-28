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
// listen: the listening service, which both apps use. wear: the Wear OS watch app.
include(":pet")
include(":listen")
include(":phone")
include(":wear")
