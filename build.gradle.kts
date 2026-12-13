// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.

// Surface FULL failure details (assertion messages + stack traces) for
// failed unit tests — the CI workflow greps them into ::error
// annotations so a red run explains itself without downloading reports.
subprojects {
    // Stage 2.3: force kotlin-stdlib back to the plugin line version.
    // Without this, androidx/compose graphs pull kotlin-stdlib 2.4.21
    // (metadata 2.4.0) onto modules compiled by AGP's embedded 2.2.0
    // compiler ("kotlin.Unit … metadata 2.4.0, compiler 2.2.0").
    configurations.configureEach {
        resolutionStrategy.force(
            "org.jetbrains.kotlin:kotlin-stdlib:2.2.20",
            "org.jetbrains.kotlin:kotlin-stdlib-common:2.2.20",
        )
    }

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
