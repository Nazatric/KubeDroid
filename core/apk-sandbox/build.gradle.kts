plugins {
    alias(libs.plugins.android.library)
    // Kotlin line: applies the compose plugin so this module compiles
    // with kotlinc 2.4.21 (reads stdlib 2.4 androidx graphs pull; see
    // gradle/libs.versions.toml [plugins] matrix note). No composables here.
    alias(libs.plugins.compose)
    // @Serializable codegen for AgentProtocol/Snapshot wire types.
    alias(libs.plugins.serialization)
}

android {
    namespace = "ai.kubedroid.core.apksandbox"
}

dependencies {
    // The compose plugin (Kotlin 2.4.21 line — see libs.versions.toml)
    // activates the compose compiler, which requires
    // androidx.compose.runtime on the classpath even in modules with no
    // composables. Runtime-only: implementation, not api.
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    // Vendored BlackBox virtual engine (Apache-2.0, third_party/NOTICE).
    // `api`: SandboxUiAgent's supertype (AppLifecycleCallback) and the
    // BlackBoxCore types in public signatures must reach consumers.
    api(project(":third_party:bcore"))
    implementation(project(":core:common"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
