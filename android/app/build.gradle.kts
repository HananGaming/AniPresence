// AGP 9.x has built-in Kotlin support: do NOT apply org.jetbrains.kotlin.android.
// See the top-level build file. Dependencies are pinned here directly to keep
// the scaffold simple; move to a version catalog if the list grows.

val hasDiscordAar = file("libs/discord_partner_sdk.aar").exists()
val discordAppIdRaw = providers.gradleProperty("discordAppId").getOrElse("0")
    .filter { it.isDigit() }.ifEmpty { "0" }
val anilistClientId = providers.gradleProperty("anilistClientId").getOrElse("")
val malClientId = providers.gradleProperty("malClientId").getOrElse("")

// Release signing: CI decodes RELEASE_KEYSTORE_B64 into a temp .p12 and
// passes its path/passwords via env (never committed). Without it, the
// release build falls back to the debug key so local assembleRelease
// stays installable. See .github/workflows/release.yml.
val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE")?.takeIf { it.isNotBlank() }
val releaseStorePassword = System.getenv("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: "anipresence"
val releaseKeyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: releaseStorePassword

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
        versionCode = 5
        versionName = "1.0.1"

        // Public identifiers only (no secrets in the APK): AniList/MAL
        // login is brokered by the Cloudflare Worker (docs/cloudflare-worker.md),
        // Discord uses unauthenticated RPC (Social SDK >= 1.10). See docs/.
        buildConfigField("boolean", "HAS_DISCORD_SDK", hasDiscordAar.toString())
        buildConfigField("long", "DISCORD_APP_ID", "${discordAppIdRaw}L")
        buildConfigField("String", "ANILIST_CLIENT_ID", "\"$anilistClientId\"")
        buildConfigField("String", "MAL_CLIENT_ID", "\"$malClientId\"")

        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }

        externalNativeBuild {
            cmake {
                cppFlags("-std=c++20")
                arguments("-DDISCORD_SDK_REAL=${if (hasDiscordAar) "ON" else "OFF"}")
            }
        }
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (releaseKeystorePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        prefab = hasDiscordAar
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Official Discord Social SDK (Portal-gated AAR in libs/). Declaring
    // the dependency is also what enables Prefab publishing, which the
    // C++ bridge needs via find_package(discord_partner_sdk). Without
    // the AAR the stub bridge is built instead (see CMakeLists.txt).
    if (hasDiscordAar) {
        implementation(files("libs/discord_partner_sdk.aar"))
    }

    testImplementation("junit:junit:4.13.2")
}

// Optional: build the Rust core into jniLibs when cargo-ndk is installed.
//   cargo install cargo-ndk
//   ./gradlew :app:buildRustCore
// The app also runs (with a Kotlin fallback analyser) when the .so is absent.
val cargoNdk = System.getenv("PATH")
    ?.split(File.pathSeparator)
    ?.map { File(it, "cargo-ndk") }
    ?.firstOrNull { it.exists() }

if (cargoNdk != null) {
    tasks.register<Exec>("buildRustCore") {
        workingDir(rootProject.file("../rust"))
        commandLine(
            cargoNdk.absolutePath,
            "-t", "arm64-v8a",
            "-t", "x86_64",
            "-o", layout.projectDirectory.dir("src/main/jniLibs").asFile.absolutePath,
            "build", "--release"
        )
    }
}
