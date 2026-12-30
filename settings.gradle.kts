pluginManagement {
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

rootProject.name = "Qal"

include(":app")
include(":core:design")
include(":core:model")
include(":render")
include(":core:data")
include(":core:media")
include(":feature:import")
include(":feature:export", ":feature:transcribe")
include(":feature:billing")
include(":feature:projects")
include(":feature:editor")
