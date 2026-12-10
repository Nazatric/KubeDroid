plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.kubedroid.core.sandbox"
}

dependencies {
    testImplementation(libs.junit)
}
