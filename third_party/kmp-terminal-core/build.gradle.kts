// Vendored from JohNan/kmp-terminal-emulator @ v1.2.2 (Apache-2.0, see LICENSE).
// Maven Central does not serve io.github.johnan:terminal-core (resolution
// walks into jitpack and fails), so the pure-Kotlin commonMain sources are
// built here as a JVM library. Verified: no expect/actual in this module.
// Used by :core:terminal for the VT/ANSI engine (NOTICE credits upstream).
plugins {
    alias(libs.plugins.kotlin.jvm)
    // java-library (not plain java): real api/implementation separation —
    // kotlinx-datetime's newer kotlin-stdlib must NOT leak onto consumer
    // compile classpaths (AGP's embedded 2.2.0 compiler chokes on
    // metadata 2.4.0). kotlin-jvm alone applies plain `java`, whose
    // outgoing compile variant re-exports implementation deps.
    id("java-library")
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
    // implementation, not api: kotlinx-datetime 0.8 pulls a kotlin-stdlib
    // newer than AGP's embedded 2.2.0 compiler can read (metadata 2.4.0
    // broke :core:sandbox). Consumers only need kmp's own classes — both
    // consumers already declare coroutines themselves.
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.datetime)
}
