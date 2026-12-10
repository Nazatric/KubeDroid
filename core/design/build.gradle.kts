plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ai.kubedroid.core.design"

    buildFeatures {
        compose = true
    }
}

dependencies {
    // The theme types (ColorScheme, Typography, MaterialExpressiveTheme) leak into every
    // consumer, so Compose Material 3 is part of this module's API surface.
    api(platform(libs.compose.bom))
    api(libs.compose.material3)
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.compose.runtime)

    testImplementation(libs.junit)
}
