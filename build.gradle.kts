// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.

// Surface FULL failure details (assertion messages + stack traces) for
// failed unit tests — the CI workflow greps them into ::error
// annotations so a red run explains itself without downloading reports.
subprojects {
    // Kotlin toolchain pin: AGP 9.5.3's embedded compiler is 2.2.0 (reads
    // metadata up to 2.3.0), but androidx/compose/kmp graphs request
    // kotlin-stdlib up to 2.4.21 — conflict resolution would hand the
    // non-Kotlin-plugin modules (e.g. :core:sandbox) a stdlib their
    // compiler cannot read ("kotlin.Unit … metadata 2.4.0"). Force the
    // 2.2 line everywhere: every compiler in the build (2.2.0 embedded,
    // 2.4.x plugin-driven) reads it, and no dependency here needs 2.4
    // stdlib APIs at runtime.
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
