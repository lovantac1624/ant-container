plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "hieu9779.automate.core.detection"
    compileSdk = 36
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = 28

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")
                cFlags += listOf("-O3", "-fvisibility=hidden", "-ffunction-sections", "-fdata-sections")
            }
        }

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation(project(":automate:core-domain"))

    // Unbundled ML Kit OCR (downloads model via Google Play Services instead of bundling ~12-18MB)
    implementation(libs.play.services.mlkit.text.recognition)
    implementation(libs.timber)
    implementation(libs.koin.android)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)

    // JVM unit tests for the pure matching logic (scale plan +
    // multi-scale search over synthetic GrayImages; NativeVision
    // falls back to its Kotlin matcher off-device).
    testImplementation(libs.junit)
}
