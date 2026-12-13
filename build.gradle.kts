// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.

// Surface FULL failure details (assertion messages + stack traces) for
// failed unit tests — the CI workflow greps them into ::error
// annotations so a red run explains itself without downloading reports.
subprojects {
    // NO kotlin-stdlib resolutionStrategy.force here (Stage 2.3 lesson):
    // forcing 2.2.20 hung :core:mcp-server tests at runtime and 2.3.0
    // threw NoClassDefFoundError inside kotlin-stdlib itself. The compile
    // side is solved in gradle/libs.versions.toml instead — every android
    // module applies the compose plugin at the kotlin line (2.4.21) so all
    // compilers read stdlib 2.4 and emit mutually-readable metadata.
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
