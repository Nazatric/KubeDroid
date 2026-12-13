plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.serialization)
}

android {
    namespace = "ai.kubedroid.core.common"
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // TapBus (P2): tap-coordinate broadcast SharedFlow consumed by the
    // MCP input tools and the Live preview.
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
