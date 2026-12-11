plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
}

// CI decodes ANDROID_KEYSTORE_BASE64 to this path and exports the password env vars.
// Local builds without the env fall back to the debug key so `assembleRelease` still works.
val releaseKeystorePath: String? = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    namespace = "ai.kubedroid.app"

    buildFeatures {
        compose = true
    }

    defaultConfig {
        applicationId = "ai.kubedroid.app"
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            // ARM64-only product, per the build contract.
            abiFilters += listOf("arm64-v8a")
        }
    }

    packaging {
        jniLibs {
            // Android 14+ W^X blocks execve() of app-writable files, so every
            // engine binary (shroot CLI, proot, loader, busybox) ships read-only
            // in the APK and is extracted to nativeLibraryDir. Legacy packaging
            // keeps them as real files instead of uncompressed zip entries.
            useLegacyPackaging = true
            keepDebugSymbols += listOf(
                "**/libshroot.so",
                "**/libshroot_guest_*.so",
                "**/libproot.so",
                "**/libproot_loader.so",
                "**/libbusybox.so",
            )
        }
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:design"))
    implementation(project(":core:sandbox"))
    implementation(project(":core:agent-bridge"))
    implementation(project(":core:mcp-server"))
    implementation(project(":core:apk-sandbox"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:workspace"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:bootstrap"))
    implementation(project(":feature:preview"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(libs.junit)
}
