# Development Roadmap

Status legend: `[x]` done, `[~]` partially verified, `[ ]` planned.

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

- [x] Keystore-backed encrypted token storage.
- [x] HTTP JSON client on `HttpURLConnection` (stdlib only).
- [x] AniList GraphQL client and OAuth (implicit grant).
- [x] MyAnimeList REST client and OAuth (authorization code + PKCE, refresh).
- [x] Account and tracking repositories, expiry handling.

## M3 - Playback detection

- [x] `NotificationListenerService` + `MediaSessionManager` monitoring.
- [x] Rust parsing/matching of detected media.
- [x] Current playback state with persisted user corrections.
- [x] YouTube Music track detection.

## M4 - Progress sync

- [x] Durable pending-update queue with dedupe and retry classification.
- [x] Provider push with auth-expiry handling and conflict checks.
- [x] Sync status surfaced in the UI.

## M5 - UI

- [x] Home dashboard with live state.
- [x] Activity screen (detected media, correct/match, progress).
- [x] Tracking search and anime details.
- [x] Account screens (connect, disconnect, status).
- [x] Discord screen (presence preview, toggles, connection state).
- [x] Settings (detection, sync, presence, interface toggles).

## M6 - Presence

- [x] Presence engine using Rust formatting.
- [x] Discord IPC protocol (Rust) and Android local-socket transport, with the
      stock-Android limitation documented in the UI and docs.
- [x] YouTube Music presence.

## M7 - Quality and delivery

- [~] Unit tests: Rust executed (41 passing); Kotlin tests written but blocked
      locally by the sandbox, executed by CI.
- [~] Lint / formatting: unavailable locally (no rustfmt/clippy components, no
      network); CI runs them.
- [x] README, architecture, JNI and API docs updated.
- [x] Development report with verified results and known limitations.
- [x] Git commits per milestone.
