// Native PTY terminal core: Horus-derived terminal_pty.c (MIT, see NOTICE)
// + kmp-terminal-emulator VT engine (Apache-2.0, see NOTICE).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ai.kubedroid.core.terminal"

    ndkVersion = "29.0.13846066"

    buildFeatures {
        compose = true
    }

    defaultConfig {
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/cpp/Android.mk")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
        warningsAsErrors = false
        disable.addAll(listOf("UnusedResources", "RestrictedApi"))
        checkOnly.addAll(listOf("NewApi", "InlinedApi"))
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(project(":third_party:kmp-terminal-core"))
    // JetBrains Mono (res/font) + theme tokens for the renderer.
    implementation(project(":core:design"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
