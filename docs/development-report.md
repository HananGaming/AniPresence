# Development Report

Updated per milestone. Verified results only; unverified items are labelled.

## Environment

| Capability | Status |
| --- | --- |
| `:app:compileDebugKotlin` (Gradle 9.6, AGP 9.5.3, JDK 17) | Verified working offline |
| Rust host tests | Verified: 41 tests pass via a host-only copy of the core |
| JVM unit test execution | Blocked locally: sandbox rejects absolute paths for `aapt2`; JUnit is also absent from the offline cache |
| Android APK assembly | Blocked locally: no Android Rust targets installed and no network |
| Android device / emulator | Not available |
| GitHub push | Blocked: no credentials and no shell network access |

## Milestones

### M1 - Rust core engine

- Added `media`, `matching`, `sync`, `presence` modules and the JNI bridge.
- Kotlin: `NativeWire`, `RustCore` (main-safe wrapper with typed results).
- Tests: 33 Rust host tests passed at that point; Kotlin main sources compiled.
- Not exercised locally: JNI crossing (needs a device and the cross-compiled library).

### M2 - Data layer

- Keystore-backed AES-GCM `SecureTokenStore`, `HttpJsonClient`
  (`HttpURLConnection`), `ApiResult`.
- AniList GraphQL client + implicit-grant OAuth; MyAnimeList REST client +
  PKCE (`plain`, as MAL documents) with single-flight refresh.
- `AccountRepository`, `TrackingRepository`, manual `AppContainer`.
- Verified: `:app:compileDebugKotlin`. OAuth details checked against
  AniList/MyAnimeList documentation.

### M3/M4 - Detection and sync

- `PlaybackNotificationListener` (MediaSession primary, notification extras
  fallback, no foreground service) feeding `PlaybackRepository`; Rust parses
  titles and episodes; corrections override results.
- Durable `PendingUpdateStore` queue, `SyncCoordinator` with Rust decisions,
  dedupe, auth/rate-limit/network classification.
- Verified: `:app:compileDebugKotlin`. Not verifiable locally: real media
  sessions on a device.

### M5 - UI

- Home dashboard, Activity (corrections, search, entry, progress push),
  Accounts (client ID, browser OAuth, deep-link redirect), Discord (toggles and
  live Rust preview), Settings (detection/sync/interface toggles).
- Deep link: `anipresence://oauth/<provider>` on a `singleTop` activity.
- Verified: `:app:compileDebugKotlin`, resource generation.

### M6 - Presence

- Rust `discord` module (frame codec, handshake/SET_ACTIVITY/clear payloads,
  READY detection) with tests; Android `DiscordIpcClient` over `LocalSocket`;
  `PresenceManager` publishes only on change while connected.
- YouTube Music sessions are detected as music and produce music presence.
- Limitation: stock Android has no Discord IPC endpoint. The UI states this and
  reports the real connection state; no user-token automation is used.

### M7 - Quality and delivery

- Rust: 41 host tests pass (`cargo test` in a host-only copy).
- Kotlin: main sources compile. JVM tests were written for the pure logic
  (wire format, OAuth URLs/PKCE, queue and correction codecs) but cannot run in
  this sandbox.
- Docs updated: README, architecture, JNI wire formats, API integration,
  roadmap.

## Known limitations

- Playback detection depends on apps publishing a MediaSession or media
  notification; apps that publish neither are not detected.
- OAuth setup requires the user to register client IDs with the providers.
- Discord Rich Presence on stock Android requires the Discord Social SDK; the
  IPC transport only works with a reachable socket.
- No guaranteed background sync scheduler: the durable queue is replayed on
  the next detection or manual sync.
- OAuth pending state is in memory; if Android kills the process during the
  browser round trip, the user retries the connection.

## Git

Each milestone is committed locally. Pushing to GitHub is not possible from
this sandbox (no network access, no credentials), so the remote has not been
updated and no push is claimed.
