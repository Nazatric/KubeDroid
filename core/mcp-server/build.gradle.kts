plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.kubedroid.core.mcpserver"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:sandbox"))
    implementation(project(":core:apk-sandbox"))

    // MCP Kotlin SDK (research §6): KtorServer.kt exposes
    // `Application.mcpStreamableHttp { server }`; ktor is NOT transitive.
    // Pinned 0.14.0 — see gradle/libs.versions.toml for the Kotlin 2.4 / AGP 9.5.3
    // incompatibility note; 0.14.0 has the identical mcpStreamableHttp/addTool API.
    api(libs.kotlin.sdk.server)
    implementation(libs.ktor.server.cio)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
