plugins {
    alias(libs.plugins.android.library)
    // Kotlin line: applies the compose plugin so this module compiles
    // with kotlinc 2.4.21 (reads stdlib 2.4 androidx graphs pull; see
    // gradle/libs.versions.toml [plugins] matrix note). No composables here.
    alias(libs.plugins.compose)
}

android {
    namespace = "ai.kubedroid.core.sandbox"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:terminal"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
