pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "OpenBadge"

// Application module
include(":app")

// Core modules (created progressively as responsibilities justify them)
include(":core:common")
include(":core:protocol")
include(":core:transfer")
include(":core:media")
include(":core:bluetooth")
include(":core:designsystem")
