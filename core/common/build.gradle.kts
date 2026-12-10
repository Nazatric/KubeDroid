plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.kubedroid.core.common"
}

dependencies {
    testImplementation(libs.junit)
}
