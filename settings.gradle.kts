pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "sideline-radio"
include(":app")
include(":baselineprofile")
include(":core")
include(":platform-android")
include(":ui")
include(":detekt-rules")
