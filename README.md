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
│   ├── implementation-plan.md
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

## Configuration (local, never commit secrets)

Public client IDs go in `android/gradle.properties` (override locally):

```properties
discordAppId=123456789012345678   # Discord Developer Portal application ID
anilistClientId=...               # AniList app, redirect URI: anipresence://anilist-auth
malClientId=...                   # MAL app, redirect URI: anipresence://mal-auth
```

Discord presence uses the **Discord Social SDK ≥ 1.10 (C++)** with
unauthenticated RPC to the installed Discord app. Download the SDK from
the Developer Portal (enable Social SDK for your app first) and place
`discord_partner_sdk.aar` (under `lib/release/` in the zip) in
`android/app/libs/`. Without it the app builds with a stub bridge and
presence stays disabled. Upload 1024×1024 art assets in the Portal's
Rich Presence tab for source/provider icons. See
`docs/implementation-plan.md`.

## Build

```bash
# Rust core
cd rust && cargo test

# Rust core for Android (optional locally; CI does this) — needs cargo-ndk
cargo install cargo-ndk
cd android && gradle :app:buildRustCore

# Android app
cd android && gradle :app:assembleDebug
```

Android usage: grant **Notification access** (Settings → Notification
access → AniPresence) so the app can read media sessions, connect
AniList/MAL in-app, then play something — anime syncs progress and
music shows as a Listening presence when the Discord app is installed
and signed in with activity sharing enabled.


## Accounts and APIs

- AniList GraphQL API: https://docs.anilist.co/
- MyAnimeList API v2: https://myanimelist.net/apiconfig/references/api/v2

OAuth client IDs/secrets and tokens are never committed. Configure them locally (see `docs/api-integration.md`).

## License

No license has been chosen yet.
