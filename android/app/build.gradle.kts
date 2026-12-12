plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.anipresence"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.anipresence"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Keep these in sync with rust/build-android.sh.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // JVM tests exercise pure Kotlin logic; they do not need merged
            // Android resources on the classpath.
            isIncludeAndroidResources = false
        }
    }
}

// Build the native core as part of APK assembly so a clean checkout cannot
// silently produce an APK with a missing Rust library. JVM unit tests do not
// depend on this task and can still exercise the missing-library fallback.
val buildRustCore = tasks.register<Exec>("buildRustCore") {
    group = "build"
    description = "Cross-compiles the Rust core for the configured Android ABIs."
    workingDir = rootDir
    commandLine("bash", "${rootDir}/../rust/build-android.sh")
}

tasks.matching { task ->
    task.name == "assembleDebug" || task.name == "assembleRelease"
}.configureEach {
    dependsOn(buildRustCore)
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.activity.compose)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.datastore.preferences)
    implementation(libs.gson) {
        // Annotation-only dependency; not needed at compile or runtime.
        exclude(group = "com.google.errorprone", module = "error_prone_annotations")
    }
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.espresso.core)
}
