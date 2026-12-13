// Root build script: plugin versions live in gradle/libs.versions.toml and are applied
// per module. The AGP settings plugin (settings.gradle.kts) owns compileSdk/minSdk/targetSdk.

// Surface FULL failure details (assertion messages + stack traces) for
// failed unit tests — the CI workflow greps them into ::error
// annotations so a red run explains itself without downloading reports.
subprojects {
    // Stage 2.3 stdlib pin — the exact middle of a three-way vise:
    //  * androidx/compose graphs pull kotlin-stdlib 2.4.21 (metadata 2.4.0),
    //    which AGP's embedded 2.2.0 compiler CANNOT read;
    //  * io.modelcontextprotocol:kotlin-sdk-server 0.14.0 is built on
    //    Kotlin 2.3 and needs stdlib >= 2.3 at RUNTIME (a 2.2.20 force
    //    compiled fine but hung :core:mcp-server server tests);
    //  * kotlin-stdlib 2.3.0 has metadata 2.3.0 — readable by every 2.2.0
    //    compiler here (reads <= 2.3.0) — and satisfies the SDK at runtime.
    configurations.configureEach {
        resolutionStrategy.force(
            "org.jetbrains.kotlin:kotlin-stdlib:2.3.0",
            "org.jetbrains.kotlin:kotlin-stdlib-common:2.3.0",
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
