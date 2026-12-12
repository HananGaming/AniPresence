# Architecture

## Overview

AniPresence is an Android application that observes media playback on the device, matches it to an anime entry, and synchronizes watch progress with AniList and MyAnimeList. Discord Rich Presence is optional.

```text
┌──────────────────────────── Android (Kotlin) ────────────────────────────┐
│                                                                          │
│  MediaSession / NotificationListener ──▶ PlaybackRepository              │
│                                              │                           │
│                                              ▼                           │
│                                        MatchService ──JNI──▶ Rust Core   │
│                                              │                           │
│                                              ▼                           │
│                                        SyncQueue (Room) ──▶ SyncWorker   │
│                                              │              │            │
│                                              ▼              ▼            │
│                                        Presence       AniList / MAL     │
│                                        (Discord)      (HTTPS APIs)       │
└──────────────────────────────────────────────────────────────────────────┘
```

## Responsibilities

### Kotlin (Android layer)
- Services, permissions, notifications and lifecycle.
- MediaSession and NotificationListener integration.
- UI (Jetpack Compose) and app state.
- Encrypted token storage (Android Keystore-backed).
- Networking, sync queue persistence, WorkManager scheduling.
- JNI bridge and model mapping.

### Rust (core engine)
- Title normalization and matching heuristics.
- Episode extraction from noisy media metadata.
- Sync decision rules (dedupe, conflict policy).
- Platform-agnostic parsing and validation.

Rule of thumb: if it needs Android APIs or user interaction, it stays in Kotlin. If it is deterministic data processing worth sharing or testing in isolation, it goes to Rust.

## Module layout

```text
android/
  app/                      # application module
    src/main/kotlin/         # Kotlin app code + JNI bridge (com.anipresence.core)
    src/main/res/            # resources (theme, strings, icon)
  build.gradle.kts          # Gradle root build file
  settings.gradle.kts

rust/
  Cargo.toml                # anipresence-core crate (jni dependency is Android-only)
  src/lib.rs                # core logic (no JNI types)
  src/jni_bridge.rs         # JNI boundary layer (Android targets only)
  build-android.sh          # cross-compiles the core into android jniLibs
```

As the app grows, the Android side should split into feature and core modules (see the global `android-kotlin` skill references). Keep the Rust crate free of JNI types; add the JNI bridge as a separate boundary layer.

## Data flow

1. **Detect** playback events from `MediaSession` (preferred) or media notifications (fallback).
2. **Normalize** the event into a `PlaybackEvent` (title, episode, position, source package).
3. **Match** against cached provider metadata; produce a `MatchResult` with a confidence score.
4. **Decide** whether to enqueue a sync intent (only when progress actually changed).
5. **Sync** through a rate-limited worker with retries and conflict checks.
6. **Publish** optional Discord presence updates on meaningful state changes only.

## Background execution

- Use a foreground service only for active, user-visible tracking and declare the correct foreground service type.
- Use WorkManager for deferrable sync/retry work with network constraints.
- Respect Doze, app standby, and OEM background restrictions; never promise exact timing.
- Debounce noisy media callbacks; avoid waking the network on every playback tick.

## Persistence

- Tokens: encrypted storage backed by Android Keystore (never plain preferences).
- Sync queue and media mappings: local database (Room) with an explicit schema and migrations.
- Settings: DataStore.

## Error model

- Rust returns typed errors; the JNI boundary maps them to Kotlin results/exceptions (see `docs/jni.md`).
- Expected failures (auth expired, rate limited, network) are modeled as domain results, not crashes.
- No panic may cross the JNI boundary.

## Security and privacy

- No secrets in the repository; OAuth client secrets stay out of the app when possible.
- No tokens in logs.
- Notification access is opt-in and only media-related fields are processed.
- Provide per-feature toggles (detection, sync, presence).

## Compatibility

- Choose `minSdk` based on required APIs and verify runtime behavior with version checks.
- MediaSession metadata and notification extras vary by app and OEM; always handle missing data.
- Test on multiple Android versions and ABIs.

## References

- Android app architecture: https://developer.android.com/topic/architecture
- Background tasks: https://developer.android.com/develop/background-work/background-tasks
- Media3 session: https://developer.android.com/media/media3/session
- AniList API: https://docs.anilist.co/
- MyAnimeList API: https://myanimelist.net/apiconfig/references/api/v2
