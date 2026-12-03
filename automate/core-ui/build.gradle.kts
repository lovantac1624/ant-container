plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "hieu9779.automate.core.ui"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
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

    buildFeatures {
        compose = true
    }
}

composeCompiler {
    stabilityConfigurationFile = rootProject.file("automate/stability_config.conf")
}

dependencies {
    implementation(project(":automate:core-domain"))
    
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended) // Extended Material Icons
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose) // For CaptureCoordinator interface
    
    implementation(libs.timber)
    
    // Foldable device support
    implementation(libs.window.manager)
}
