# AniPresence

AniPresence is a native Android application foundation for anime activity tracking. Kotlin owns the Android experience and device integrations; a small Rust core provides reusable title processing through JNI. AniList, MyAnimeList, and Discord connections are planned milestones, not simulated integrations.

## Current status

The first application foundation includes:

- A Jetpack Compose Material 3 dark interface with Home, Anime Activity, AniList, MyAnimeList, Discord, and Settings destinations.
- Honest playback and account states: playback detection, provider OAuth/synchronization, and Discord Rich Presence are **not implemented** and are labelled accordingly.
- A working Kotlin → JNI → Rust title-normalization path. The Home normalization tool reports loading, success, unavailable-library, and error states without running native work on the Android main thread.
- Rust host unit tests and Android instrumentation coverage for the native contract.
- A small Preferences DataStore setting for the normalization tool; no credentials or tokens are stored.
- Reproducible Gradle/Rust build inputs and a GitHub Actions workflow that builds and uploads the debug APK.

See [docs/architecture.md](docs/architecture.md) for boundaries and [docs/jni.md](docs/jni.md) for the native contract. Provider API behavior and future OAuth requirements are documented in [docs/api-integration.md](docs/api-integration.md).

## Project structure

```text
AniPresence/
├── android/                   # Android application (Kotlin, Gradle Kotlin DSL)
│   ├── app/src/main/kotlin/   # Activity, Compose screens, state, DataStore, JNI adapter
│   ├── app/src/main/res/      # Theme, strings and launcher resources
│   ├── app/src/test/          # JVM tests (including missing-native-library behavior)
│   ├── app/src/androidTest/   # Device/emulator JNI instrumentation tests
│   ├── gradle/                # Version catalog and Gradle wrapper
│   └── gradlew
├── rust/                      # anipresence-core and Android JNI boundary
│   ├── src/lib.rs             # Platform-independent normalization and tests
│   ├── src/jni_bridge.rs      # Android-only JNI translation and error boundary
│   ├── Cargo.toml
│   ├── Cargo.lock
│   └── build-android.sh       # Pinned NDK/ABI cross-compilation
├── docs/
├── tests/                     # Cross-cutting fixtures and test assets
└── .github/workflows/         # Rust checks, Android build/tests and APK artifact
```

## Requirements

- JDK 17.
- Android SDK platform 36 and Build Tools 36.0.0.
- Android NDK **28.2.13676358**. Set `ANDROID_NDK_HOME`, or install that exact version under `ANDROID_HOME/ndk`.
- Rust **1.85 or newer** with Cargo and the Android targets:

  ```bash
  rustup target add aarch64-linux-android x86_64-linux-android
  ```

The Gradle wrapper is committed; a separately installed Gradle is not required. `android/app/build.gradle.kts` and `rust/build-android.sh` use the same two ABIs and NDK version. `ANIPRESENCE_MIN_SDK` and `ANIPRESENCE_NDK_VERSION` can override the script defaults when deliberately changing the project configuration.

## Build and test

Run host-side Rust checks from the repository root:

```bash
cd rust
cargo fmt --check
cargo clippy --all-targets --locked -- -D warnings
cargo test --locked
```

Build the Android debug APK from `android/`:

```bash
cd android
./gradlew :app:assembleDebug
```

APK assembly invokes `rust/build-android.sh`, cross-compiles the Rust core for `arm64-v8a` and `x86_64`, and packages both libraries. The output is:

```text
android/app/build/outputs/apk/debug/app-debug.apk
```

Run JVM tests and lint with:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

The real JNI success path requires a device or emulator with one of the packaged ABIs:

```bash
./gradlew :app:connectedDebugAndroidTest
```

To build only the native libraries without assembling an APK:

```bash
./rust/build-android.sh
```

The `jniLibs/` output is generated and ignored by Git. Do not commit native binaries or credentials.

## Continuous integration

`.github/workflows/android-build.yml` runs on the main branch, feature branches, and pull requests. It checks Rust formatting/lints/tests, builds the native libraries and debug APK, runs Kotlin JVM tests and Android lint, verifies both native ABI entries, and uploads `anipresence-debug-apk` as a workflow artifact. Device/emulator instrumentation is a separate verification step and must not be inferred from a successful host build.

## Feature boundaries

| Area | Foundation behavior |
| --- | --- |
| Compose UI/navigation | Implemented for the six requested destinations |
| Rust title normalization | Implemented and callable from Kotlin through JNI |
| Local settings | Only the explicit non-sensitive normalization-tool preference |
| AniList / MyAnimeList | Not connected; OAuth and synchronization are deferred |
| Playback detection | Coming soon; no listener or media permission is requested |
| Discord | Coming soon; no presence client or user-token automation |

## Accounts and API references

- AniList GraphQL: <https://docs.anilist.co/>
- MyAnimeList API v2: <https://myanimelist.net/apiconfig/references/api/v2>
- Android architecture: <https://developer.android.com/topic/architecture>
- Jetpack Compose setup: <https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler>

OAuth client IDs/secrets and access tokens must remain in local, ignored configuration or a secure future token store. They are never committed or hardcoded.

## License

No license has been chosen yet.
