plugins {
    id("com.android.application")
}

android {
    namespace = "com.anipresence"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.anipresence"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Dependencies will be added as features land. Keep them in
    // android/gradle/libs.versions.toml once a version catalog is introduced.
}
