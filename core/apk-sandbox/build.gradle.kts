plugins {
    alias(libs.plugins.android.library)
    // @Serializable codegen for AgentProtocol/Snapshot wire types.
    alias(libs.plugins.serialization)
}

android {
    namespace = "ai.kubedroid.core.apksandbox"
}

dependencies {
    // Vendored BlackBox virtual engine (Apache-2.0, third_party/NOTICE).
    implementation(project(":third_party:bcore"))
    implementation(project(":core:common"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
