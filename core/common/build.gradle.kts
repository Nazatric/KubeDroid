plugins {
    alias(libs.plugins.android.library)
    // Kotlin line: applies the compose plugin so this module compiles
    // with kotlinc 2.4.21 (reads stdlib 2.4 androidx graphs pull; see
    // gradle/libs.versions.toml [plugins] matrix note). No composables here.
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

android {
    namespace = "ai.kubedroid.core.common"
}

dependencies {
    // The compose plugin (Kotlin 2.4.21 line — see libs.versions.toml)
    // activates the compose compiler, which requires
    // androidx.compose.runtime on the classpath even in modules with no
    // composables. Runtime-only: implementation, not api.
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.kotlinx.serialization.json)
    // TapBus (P2): tap-coordinate broadcast SharedFlow consumed by the
    // MCP input tools and the Live preview.
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
