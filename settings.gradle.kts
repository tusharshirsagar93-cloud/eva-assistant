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

rootProject.name = "EVA-Assistant"
include(":app")
include(":core")
include(":core-ui")
include(":core-data")
include(":ai-gemini")
include(":offline-engine")
include(":voice-recognition")
include(":wake-word")
include(":feature-home")
include(":feature-chat")
include(":feature-voice")
include(":feature-memory")
include(":feature-settings")
include(":feature-automation")
