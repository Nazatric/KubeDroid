// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.
plugins {
    // AGP 9.0-9.5 aligns its built-in Kotlin to any Kotlin Gradle plugin declared
    // in this top-level block (must be >= 2.2.10). The MCP Kotlin SDK ships
    // Kotlin 2.4 metadata, so the whole build compiles at kotlin = 2.4.21.
    alias(libs.plugins.compose) apply false
}
