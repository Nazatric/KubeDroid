plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.kubedroid.core.data"
}

dependencies {
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
