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
        maven("https://jitpack.io") {
            content { includeGroup("com.github.bhlangonijr") }
        }
    }
}

rootProject.name = "shah"
include(
    ":app",
    ":core:chess",
    ":core:engine",
    ":core:analysis",
    ":core:sources",
    ":core:data",
    ":core:coach",
    ":core:update",
    ":core:designsystem",
)
