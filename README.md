# AniPresence

AniPresence is an Android app that detects anime playback on your device and keeps your watch progress in sync with AniList and MyAnimeList, with optional Discord Rich Presence.

## Status

Initial project scaffold. The Android app, Rust core engine and JNI bridge are being set up; see `docs/` for the intended architecture.

## Structure

```text
AniPresence/
├── AGENTS.md                  # Instructions for AI coding agents
├── README.md
├── .gitignore
├── android/                   # Android app (Kotlin, Gradle)
│   ├── app/
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   └── gradle.properties
├── rust/                      # Rust core engine
│   ├── Cargo.toml
│   └── src/
├── docs/
│   ├── architecture.md
│   ├── jni.md
│   └── api-integration.md
├── .github/
│   └── workflows/
│       └── android-build.yml
└── tests/                     # Cross-cutting test assets
```

## How it works (planned)

1. **Detection** - read playback state from Android `MediaSession`s (with `NotificationListenerService` access) and fall back to media notifications.
2. **Matching** - normalize the detected title and episode, then match it to an AniList/MyAnimeList entry (Rust core).
3. **Sync** - queue progress updates locally, dedupe them, and push to the providers with rate-limit-aware retries.
4. **Presence** - optionally publish the current activity to Discord.

Kotlin owns everything Android-specific (services, permissions, UI, storage). Rust owns reusable, platform-agnostic logic and is called through JNI.

## Requirements

- JDK 17
- Gradle 9.6+ (Android Gradle Plugin 9.5.x requires Gradle 9.6.0; a wrapper should be generated and committed)
- Android SDK with the compile SDK platform and build tools
- Rust stable toolchain (for the core engine)

## Build

```bash
# Rust core
cd rust && cargo test

# Android app
cd android && gradle :app:assembleDebug
```

## Accounts and APIs

- AniList GraphQL API: https://docs.anilist.co/
- MyAnimeList API v2: https://myanimelist.net/apiconfig/references/api/v2

OAuth client IDs/secrets and tokens are never committed. Configure them locally (see `docs/api-integration.md`).

## License

No license has been chosen yet.
