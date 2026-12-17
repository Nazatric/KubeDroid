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

rootProject.name = "KubeDroid"
include(":app", ":core-ui", ":core-runtime", ":core-terminal", ":core-agent", ":feature-gui", ":feature-sandbox")
