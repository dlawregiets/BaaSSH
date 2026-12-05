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

rootProject.name = "BaaSSH"

include(
    ":app",
    ":core:common",
    ":core:model",
    ":core:designsystem",
    ":core:terminal",
    ":core:transport",
    ":core:session",
    ":core:security",
    ":core:data",
    ":core:update",
    ":feature:hosts",
    ":feature:keys",
    ":feature:terminal",
    ":feature:settings",
)
