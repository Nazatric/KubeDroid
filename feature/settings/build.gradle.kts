plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ai.kubedroid.feature.settings"

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:design"))
    // Live AI Ecosystem Inspector: container exec + config scan + MCP probe.
    implementation(project(":core:sandbox"))
    implementation(project(":core:mcp-server"))
    implementation(project(":core:apk-sandbox"))
    implementation(project(":feature:preview"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // Install-APK picker (ACTION_OPEN_DOCUMENT) in Tools & Storage.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.markdown.renderer.m3)

    testImplementation(libs.junit)
    // End-to-end MCP round-trip: SharedBrainSync payload → Inspector parser
    // → McpProbe builder (device bug: `missing url/command (type=?)`).
    testImplementation(project(":core:agent-bridge"))
    testImplementation(libs.kotlinx.coroutines.test)
}
