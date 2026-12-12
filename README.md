# AniPresence

AniPresence is a native Android app that detects anime playback on your device, matches it to your anime catalogs and keeps your watch progress in sync with AniList and MyAnimeList. Kotlin owns the Android experience; a Rust core connected through JNI does parsing, matching, sync decisions and presence formatting.

## Features

| Feature | Status |
| --- | --- |
| Playback detection (MediaSession + media notification fallback) | Implemented, needs notification access |
| Anime title/episode parsing and matching (Rust) | Implemented |
| Manual title/episode corrections | Implemented |
| AniList account (implicit OAuth) and progress sync | Implemented, needs an OAuth client ID |
| MyAnimeList account (PKCE OAuth, refresh) and progress sync | Implemented, needs an OAuth client ID |
| Durable sync queue with dedupe and retry classification | Implemented |
| Anime search, details and list entry view | Implemented |
| YouTube Music detection and presence content | Implemented |
| Discord presence content + IPC transport | Implemented; Rich Presence on stock Android is limited by Discord (see below) |
| Encrypted token storage (Android Keystore) | Implemented |

Playback detection works with apps that publish a MediaSession or a media notification. Apps that publish neither cannot be detected; AniPresence never claims otherwise.

## Discord limitation

Discord does not expose Rich Presence to third-party Android apps without the Discord Social SDK (a native library distributed by Discord). AniPresence generates the presence content in Rust, previews it, and can publish it over a Discord IPC socket when one is reachable (for example through a companion setup). It never uses user-token automation. See [docs/api-integration.md](docs/api-integration.md).

## Architecture

```text
MediaSession/Notification ─▶ PlaybackRepository ─JNI─▶ Rust (parse/match/decide)
                                     │
                    SyncCoordinator ─┴─▶ AniList / MyAnimeList (HTTPS)
                                     └─▶ PresenceManager ─▶ Discord IPC (optional)
```

Kotlin keeps everything Android-specific (services, permissions, UI, storage, networking). Rust keeps reusable, platform-agnostic logic. See [docs/architecture.md](docs/architecture.md) and [docs/jni.md](docs/jni.md).

## Project structure

```text
AniPresence/
├── android/                   # Android application (Kotlin, Gradle Kotlin DSL)
│   ├── app/src/main/kotlin/   # Activity, container, data, playback, sync, presence, UI
│   ├── app/src/main/res/      # Theme, strings and launcher resources
│   ├── app/src/test/          # JVM tests
│   ├── app/src/androidTest/   # Device/emulator JNI instrumentation tests
│   ├── gradle/                # Version catalog and Gradle wrapper
│   └── gradlew
├── rust/                      # anipresence-core and Android JNI boundary
│   ├── src/lib.rs             # normalization + module exports
│   ├── src/media.rs           # media metadata parsing
│   ├── src/matching.rs        # title scoring
│   ├── src/sync.rs            # progress decisions
│   ├── src/presence.rs        # presence content
│   ├── src/discord.rs         # Discord IPC protocol primitives
│   ├── src/jni_bridge.rs      # Android-only JNI translation
│   ├── Cargo.toml
│   └── build-android.sh       # Pinned NDK/ABI cross-compilation
├── docs/                      # Architecture, JNI, API and development docs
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

The Gradle wrapper is committed; a separately installed Gradle is not required.

## Build and test

Rust host checks:

```bash
cd rust
cargo fmt --check
cargo clippy --all-targets --locked -- -D warnings
cargo test --locked
```

Android debug APK (also cross-compiles the Rust core for `arm64-v8a` and `x86_64`):

```bash
cd android
./gradlew :app:assembleDebug
```

Output: `android/app/build/outputs/apk/debug/app-debug.apk`.

JVM tests, lint and device tests:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:connectedDebugAndroidTest   # needs a device/emulator
```

## Account setup

Client IDs are entered in the app (AniList/MyAnimeList account screens); they are public identifiers, not secrets.

1. Create an OAuth application in the provider developer settings:
   - AniList: <https://anilist.co/settings/developer>
   - MyAnimeList: <https://myanimelist.net/apiconfig>
2. Register the redirect URI exactly:
   - AniList: `anipresence://oauth/anilist`
   - MyAnimeList: `anipresence://oauth/mal`
3. Enter the client ID in the corresponding account screen and connect.

Tokens are encrypted with an Android Keystore key and never leave the device except to the provider API.

## Permissions

- `INTERNET` for provider APIs.
- Notification access (a special user-granted access, not a runtime permission) for playback detection. It can be revoked at any time in Android settings.

No media, location, contacts or storage permissions are requested.

## Documentation

- [Architecture](docs/architecture.md)
- [JNI contract](docs/jni.md)
- [API integration](docs/api-integration.md)
- [Roadmap](docs/roadmap.md)
- [Development report](docs/development-report.md)

## License

No license has been chosen yet.
