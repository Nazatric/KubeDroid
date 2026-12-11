plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "ai.kubedroid.core.mcpserver"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:sandbox"))

    // MCP Kotlin SDK (research §6): KtorServer.kt exposes
    // `Application.mcpStreamableHttp { server }`; ktor is NOT transitive.
    api(libs.kotlin.sdk.server)
    implementation(libs.ktor.server.cio)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
