pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

plugins {
    // Single source of truth for SDK levels across every module (AGP 9 settings plugin).
    // Keep the version in sync with `agp` in gradle/libs.versions.toml.
    id("com.android.settings") version "9.5.3"
}

android {
    compileSdk {
        // Compose 1.13 / material3 1.5.0 require compileSdk >= 37.1; 37.2 is the current platform.
        version = release(37) { minorApiLevel = 2 }
    }
    minSdk {
        version = release(26)
    }
    targetSdk {
        version = release(37)
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Vendored Bcore pulls com.github.tiann:FreeReflection (JitPack).
        maven("https://jitpack.io")
    }
}

rootProject.name = "KubeDroid"

include(
    ":app",
    ":core:common",
    ":core:design",
    ":core:data",
    ":core:sandbox",
    ":core:mcp-server",
    ":core:apk-sandbox",
    ":core:terminal",
    ":third_party:bcore",
    ":third_party:kmp-terminal-core",
    ":third_party:black-reflection",
    ":third_party:compiler",
    ":feature:onboarding",
    ":feature:bootstrap",
    ":feature:settings",
    ":feature:workspace",
    ":feature:preview",
)
