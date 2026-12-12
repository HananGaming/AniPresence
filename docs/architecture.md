# Architecture

## Overview

AniPresence is an Android application that observes media playback on the device, matches it to an anime entry, and synchronizes watch progress with AniList and MyAnimeList. Discord presence content is generated from the same detection state.

```text
┌──────────────────────────── Android (Kotlin) ────────────────────────────┐
│                                                                          │
│  MediaSession / NotificationListener ──▶ PlaybackRepository              │
│                                              │  (raw metadata)           │
│                                              ▼                           │
│                                        RustCore ──JNI──▶ Rust core       │
│                                              │   parse / match / decide  │
│                                              ▼                           │
│  SyncCoordinator ──▶ PendingUpdateStore (DataStore) ──▶ AniList / MAL    │
│        │                                                  (HTTPS)        │
│        └──▶ PresenceManager ──▶ Rust presence ──▶ DiscordIpcClient       │
│                                                                          │
│  Jetpack Compose UI (Home, Activity, Accounts, Discord, Settings)        │
└──────────────────────────────────────────────────────────────────────────┘
```

## Responsibilities

### Kotlin (Android layer)
- Services, permissions, notifications and lifecycle.
- MediaSession and NotificationListener integration.
- UI (Jetpack Compose) and app state.
- Encrypted token storage (Android Keystore-backed).
- Networking, sync queue persistence.
- JNI bridge and model mapping.

### Rust (core engine)
- Title normalization and matching heuristics.
- Episode extraction from noisy media metadata.
- Sync decision rules (dedupe, monotonic progress, auto-complete).
- Presence content formatting and Discord IPC protocol primitives.

Rule of thumb: if it needs Android APIs or user interaction, it stays in Kotlin. If it is deterministic data processing worth sharing or testing in isolation, it goes to Rust.

## Module layout

```text
android/app/src/main/kotlin/com/anipresence/
  MainActivity.kt              # single activity, OAuth deep links
  AniPresenceApplication.kt    # owns AppContainer
  AppContainer.kt              # manual dependency container
  core/                        # JNI bridge, RustCore wrappers, wire format
  data/
    account/                   # OAuth, tokens, account repository
    anilist/  mal/             # provider clients
    anime/                     # tracking repository and models
    correction/               # user title/episode corrections
    net/                       # HttpURLConnection JSON client, ApiResult
    UserPreferencesRepository.kt
  playback/                    # NotificationListenerService and detection state
  presence/                    # Discord IPC transport, presence pipeline
  sync/                        # durable queue and sync coordinator
  feature/                     # Compose screens + ViewModels per feature
  ui/                          # navigation, theme, shared components

rust/src/
  lib.rs                       # normalize_title + module exports
  media.rs                     # notification metadata parsing
  matching.rs                  # title scoring
  sync.rs                      # progress decisions
  presence.rs                  # Discord/music presence content
  discord.rs                   # IPC frames and payloads
  jni_bridge.rs                # JNI boundary (Android targets only)
```

## Data flow

1. **Detect** playback from `MediaSession` (primary) or media notification extras (fallback) in `PlaybackNotificationListener`.
2. **Parse** raw metadata through `RustCore.parseMedia`, which returns a cleaned title plus season/episode. User corrections override the result. Only meaningful changes are published.
3. **Match** a detected title against provider search results using the Rust scorer (`bestMatch`).
4. **Queue** the update durably per (provider, media), keeping the highest episode.
5. **Decide** with the Rust sync rules whether the provider entry actually changes; push only then.
6. **Publish** optional presence content computed by Rust when a Discord IPC connection is ready.

## Background execution

- `PlaybackNotificationListener` is a system-bound `NotificationListenerService`; it does not run a foreground service.
- Detection and sync work runs in a process-lifetime coroutine scope.
- The sync queue is durable, so updates survive process death and are replayed on the next detection or manual sync. There is no guaranteed background scheduler yet.

## Persistence

- Tokens: AES-GCM encryption with an Android Keystore key, ciphertext in private SharedPreferences.
- Settings, sync queue and corrections: Preferences DataStore.
- Backups are disabled (`android:allowBackup="false"`), so tokens are not copied off-device by backup.

## Error model

- Rust returns plain values; the JNI boundary maps panics and conversion failures to a Java `RuntimeException` and a default return (no panic crosses JNI).
- Kotlin maps native calls to `NativeResult` (Success / Unavailable / Error).
- Provider calls map to `ApiResult` (Success / Unauthorized / RateLimited / NetworkError / Failure).
- Expected failures are modeled as results, not crashes.

## Security and privacy

- No secrets in the repository; client IDs are entered by the user and are public.
- No tokens in logs; the app never logs authorization headers or redirect URIs.
- Notification access is opt-in and only media-related fields are processed.
- Per-feature toggles for detection, sync and presence.

## Compatibility

- `minSdk` 26, `targetSdk` 36.
- MediaSession metadata and notification extras vary by app and OEM; missing data is handled explicitly.
- ABIs: `arm64-v8a` (devices) and `x86_64` (emulators).

## References

- Android app architecture: https://developer.android.com/topic/architecture
- Background tasks: https://developer.android.com/develop/background-work/background-tasks
- Media session: https://developer.android.com/reference/android/media/session/MediaSessionManager
- AniList API: https://docs.anilist.co/
- MyAnimeList API: https://myanimelist.net/apiconfig/references/api/v2
