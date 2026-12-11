plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.kubedroid.core.mcpserver"
}

// The MCP Kotlin SDK is built with Kotlin 2.4 (metadata 2.4.0), which AGP 9's
// built-in Kotlin 2.2.0 compiler cannot read (it stops at 2.3.0). AGP 9 also
// refuses a separate kotlin-android plugin, so pin every org.jetbrains.kotlin
// artifact back to the toolchain version the compiler ships with.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-")) {
            useVersion("2.2.0")
            because("AGP 9 built-in Kotlin compiler reads metadata up to 2.3.0")
        }
    }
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
