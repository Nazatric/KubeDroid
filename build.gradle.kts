// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.

// Surface FULL failure details (assertion messages + stack traces) for
// failed unit tests — the CI workflow greps them into ::error
// annotations so a red run explains itself without downloading reports.
subprojects {
    // NOTE (Stage 2.3, hard-won): do NOT force kotlin-stdlib here. A global
    // 2.2.20 force compiled cleanly but hung :core:mcp-server tests at
    // runtime (MCP SDK/ktor need the naturally resolved stdlib). The
    // metadata errors that motivated the force were actually caused by the
    // compose PLUGIN version (fixed in libs.versions.toml: compose pinned
    // to 2.2.0, same rule as the serialization plugin).
    tasks.withType<Test>().configureEach {
        // Hang insurance: a wedged test fails the task (naming the module
        // in the annotation) instead of stalling the job for hours.
        timeout.set(java.time.Duration.ofMinutes(8))
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}
