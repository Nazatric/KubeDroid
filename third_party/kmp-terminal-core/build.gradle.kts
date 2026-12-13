// Vendored from JohNan/kmp-terminal-emulator @ v1.2.2 (Apache-2.0, see LICENSE).
// Maven Central does not serve io.github.johnan:terminal-core (resolution
// walks into jitpack and fails), so the pure-Kotlin commonMain sources are
// built here as a JVM library. Verified: no expect/actual in this module.
// Used by :core:terminal for the VT/ANSI engine (NOTICE credits upstream).
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        // Upstream builds on Kotlin 2.4 where kotlin.time marks used here
        // are stable; on our 2.2 toolchain they still need the opt-in.
        optIn.add("kotlin.time.ExperimentalTime")
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.datetime)
}
