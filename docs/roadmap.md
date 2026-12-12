# Development Roadmap

Status legend: `[x]` done, `[~]` in progress, `[ ]` planned.

## Environment constraints (this workspace)

- Android device/emulator: not available. Device-level features are verified by
  compilation, unit tests and lint only; instrumentation tests are written but
  cannot be executed here.
- Shell network access is unavailable, so GitHub push and dependency downloads
  cannot run from this workspace. Work is committed locally and reported.
- The sandbox rejects absolute paths for the cached `aapt2` binary, so Android
  resource processing (and therefore APK assembly and JVM unit-test execution)
  is blocked locally. `:app:compileDebugKotlin` and Rust host tests are the local
  verification loop; CI runs the full build.
- Rust Android targets are not installed, so the JNI bridge cannot be
  cross-compiled locally.

## M1 - Rust core engine

- [x] Unicode-aware title normalization.
- [x] Media metadata parsing (title, season, episode) for notifications.
- [x] Title matching with confidence scoring.
- [x] Progress sync decisions (monotonic, dedupe, auto-complete).
- [x] Discord / music presence formatting.
- [x] JNI bridge for every core function + documented wire format.

## M2 - Data layer

- [ ] Keystore-backed encrypted token storage.
- [ ] HTTP JSON client on `HttpURLConnection` (stdlib only).
- [ ] AniList GraphQL client and OAuth (implicit grant).
- [ ] MyAnimeList REST client and OAuth (authorization code + PKCE).
- [ ] Account and tracking repositories, expiry handling.

## M3 - Playback detection

- [ ] `NotificationListenerService` + `MediaSessionManager` monitoring.
- [ ] Rust parsing/matching of detected media.
- [ ] Persisted current playback with user correction.
- [ ] YouTube Music track detection.

## M4 - Progress sync

- [ ] Durable pending-update queue with dedupe and retry.
- [ ] Provider push with auth-expiry handling and conflict checks.
- [ ] Sync status surfaced in the UI.

## M5 - UI

- [ ] Home dashboard with live state.
- [ ] Activity screen (detected media, correct/match, progress).
- [ ] Tracking search and anime details.
- [ ] Account screens (connect, disconnect, status).
- [ ] Discord screen (presence preview, toggles, connection state).
- [ ] Settings (detection, sync, presence toggles).

## M6 - Presence

- [ ] Presence engine using Rust formatting.
- [ ] Discord IPC client in Rust (testable against a mock socket), honest
      Android limitation documented.
- [ ] YouTube Music presence.

## M7 - Quality and delivery

- [ ] Unit tests (JVM + Rust), lint, formatting.
- [ ] README, architecture, JNI and API docs updated.
- [ ] Development report with verified results and known limitations.
- [ ] Git commits per milestone.
