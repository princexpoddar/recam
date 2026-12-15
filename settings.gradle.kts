// FROZEN after Step 0. Do not edit (see TASKS.md §4).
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

rootProject.name = "rehearsecam"

// Shared, frozen
include(":contracts")

// Track B: Engine (pure Kotlin/JVM), owned by Person B
include(
    ":engine:core",
    ":engine:framing",
    ":engine:rehearsal",
    ":engine:compose",
    ":engine:review",
    ":engine:reframe",
    ":engine:grammar",
    ":engine:api",
    ":engine:harness",
)

// Track A: Device (Android), owned by Person A
include(
    ":app",
    ":camera",
    ":perception",
    ":voice",
    ":director",
    ":data",
    ":export",
)
