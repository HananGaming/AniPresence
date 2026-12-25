# Implementation Plan — AniPresence for Android (Discord Social SDK)

Status: **plan only, no implementation yet.** Decisions made 2026-12-25:

1. **Discord:** official **Discord Social SDK ≥ 1.10**, no-login Rich Presence via RPC first (authenticated account linking is a later, optional fallback).
2. **Scope:** anime **video** (AniList + MAL sync, `Watching` presence) **and music/podcasts** (generic `Listening` presence, no list sync), driven by Android media-session detection.

Related docs: [architecture.md](architecture.md) · [jni.md](jni.md) · [api-integration.md](api-integration.md)

---

## 1. Repo audit (verified 2026-12-25)

| Area | Current state | Gap to close |
| --- | --- | --- |
| `android/` | Skeleton only: `build.gradle.kts` (AGP 9.5.3, compile/target SDK 36, minSdk 26, JDK 17), `AndroidManifest.xml` with `INTERNET` only. No Kotlin sources, no dependencies, no version catalog, no Gradle wrapper. | Whole app: Compose UI, Room, WorkManager, networking, native (CMake/Rust) builds. |
| `rust/` | `anipresence-core`: only `normalize_title()` + 3 tests. No `jni` dependency, no Android targets configured. | Matching/episode/classifier logic + JNI boundary (see `docs/jni.md`). |
| `docs/` | Architecture, JNI and API-integration docs are sound but Discord section still says "verify a compliant path". | Resolved by §2 below. |
| CI | Rust (`fmt`/`clippy`/`test`) + `gradle :app:assembleDebug`. No NDK/Rust-Android targets, no Discord AAR handling. | Add NDK + `aarch64-linux-android`/`x86_64-linux-android` Rust targets; conditional Discord build (see §5). |
| `.gitignore` | Already ignores `local.properties`, `secrets.properties`, generated `jniLibs/`, keystores. | Add policy for `discord_partner_sdk.aar` (Phase 0 decision). |

Nothing in the scaffold conflicts with the plan; it is green-field inside the existing Kotlin + Rust split.

## 2. Discord: official SDK path (the key decision)

**Use the Discord Social SDK (C++ standalone), not** the legacy GameSDK (deprecated/unmaintained), not a raw gateway/user-token (self-bot — ToS violation, account-ban risk, already banned by `docs/api-integration.md`).

Facts verified against Discord's official docs (Dec 2026):

- Social SDK is GA on Android 7.0+ (our minSdk 26 fits), C++ or Unity/Unreal. We use **standalone C++**.
- **Rich Presence without authentication works on Android from Social SDK 1.10+**: no `Client::Connect()`, no OAuth, no Discord token storage. It publishes via RPC to the **installed, signed-in Discord Android app**. Needs only `(1)` a Developer Portal application with Social SDK enabled and its Application ID, `(2)` `Client::SetApplicationId(id)`, `(3)` `Client::UpdateRichPresence(activity, …)`.
- Android integration: add `discord_partner_sdk.aar` (from the Portal C++ download) under `app/libs/`, enable **Prefab**, then in CMake `find_package(discord_partner_sdk REQUIRED CONFIG)` + `target_link_libraries(<target> discord_partner_sdk::discord_partner_sdk)`. In Kotlin call `DiscordSocialSdkInit.setEngineActivity(this)`; in C++ define `DISCORDPP_IMPLEMENTATION` in exactly one file and pump `discordpp::RunCallbacks()` from a loop (we have no game loop — a dedicated native thread owned by the presence service, see §4).
- Exclude **Krisp** (voice noise suppression) via the documented option to cut APK size; we never use voice.
- The `.aar` merges its own permissions/service into the manifest (microphone/Bluetooth/voice-service entries) — Phase 0 must audit the merged manifest and strip anything unneeded with `tools:node="remove"` overrides.
- Authenticated path (later only): `discord-APP_ID:/authorize/callback` deep link + PKCE + `AuthenticationActivity` + `androidx.browser:1.8.0`, scopes `openid` + `sdk.social_layer_presence` (`Client::GetDefaultPresenceScopes()`).

### Presence model (`discordpp::Activity`)

| Field | Anime (`Watching`) | Music (`Listening`) |
| --- | --- | --- |
| `type` | `Watching` | `Listening` |
| `name` (`SetName`, optional override) | Series title (spike decides vs. portal app name) | `"AniPresence"` or source app label |
| `details` | `Spy x Family` | Track title |
| `state` | `Episode 12` (+ source app) | `Artist — Album` |
| `timestamps` | Start = `now − position/speed`, end = start + duration (countdown); **cleared while paused** | Same math from `PlaybackState` position/speed/duration |
| `assets.large_image` | AniList `coverImage` / MAL `main_picture` external URL, `large_url` → entry page | `ALBUM_ART_URI` if https, else uploaded generic music asset |
| `assets.small_image` | Uploaded provider/source asset key (`anilist`, `mal`, player icon) | Uploaded source asset key (`spotify`, `ytmusic`, …) |
| buttons (max 2, invisible to owner) | AniList entry, MAL entry | — (or a search URL; never fabricate one) |
| `details_url` / `state_url` | Entry page | — |

Constraints to respect: details/state are short (truncate in the template renderer, §4); uploaded art assets are 1024×1024, keys lowercased, ≤300 per app — anime covers therefore go through the **external-URL** asset path (Phase 0 verifies it works over the unauthenticated RPC transport; fallback is a generic uploaded cover + button link); update only on meaningful change, debounced (don't tick the position every second — recompute timestamps on metadata/state changes only).

## 3. Detection: Media RPC-style checking for music, anime, everything

Android has no "media RPC" API; the compliant equivalent is a **NotificationListenerService + MediaSessionManager**, which is also what the scaffold already plans:

- `NotificationListenerService` (declared with `BIND_NOTIFICATION_LISTENER_SERVICE`) is the component passed to `MediaSessionManager.getActiveSessions(component)` and `addOnActiveSessionsChangedListener(...)`. Access is opt-in via system Settings → Notification access; we process **only media fields**, never notification content.
- Per active `MediaController`, register `MediaController.Callback` (`onMetadataChanged`, `onPlaybackStateChanged`) — callbacks, **no polling** (battery). Read `MediaMetadata`: `TITLE`, `DISPLAY_TITLE`, `ARTIST`, `ALBUM`, `ALBUM_ART_URI`/`DISPLAY_ICON_URI`, `DURATION`, `MEDIA_ID`; and `PlaybackState`: state, position, speed, last-position-update time.
- Fallback where a player publishes no usable session: `onNotificationPosted` parsing of media-style notifications (`EXTRA_TITLE`/`EXTRA_TEXT`/`EXTRA_SUB_TEXT`). Used only when no session exists for that package.
- Normalise into one `PlaybackEvent(package, title, displayTitle, artist, album, artUri, durationMs, positionMs, speed, state, source)` emitted on a `StateFlow`. Selection = currently-playing session first, else most-recent paused; dedupe noisy metadata republication (some players republish identical metadata constantly) and debounce ~0.5–1 s before downstream work.
- **Classification** (seed rules, user-overridable per package: *Anime sync / Music presence only / Ignore*):
  - Music packages (Spotify, YouTube Music, Apple Music, SoundCloud, Deezer, Tidal, Amazon Music, local players…) or audio metadata (`artist`+`album`, track-length duration, `spotify:track:` media-id) → `Listening`, generic presence, **no AniList/MAL writes**.
  - Video packages (Crunchyroll, Netflix, Plex, browsers, VLC/mpv…) or episode metadata (`DISPLAY_TITLE`, season/episode patterns) → try anime match → sync + `Watching`.
  - Always ignore telecom/dialer/VoIP and our own packages.
- Lifetime: the listener service is system-bound and cheap. A foreground service (`mediaPlayback` type, declared for targetSdk 36) runs only while a session is actively playing, hosting the Discord callback thread; it stops after an idle grace period. Reviving after reboot/OEM kill is best-effort (listener rebinds automatically; never promise exact timing — see `docs/architecture.md`).

## 4. Matching, sync, presence orchestration

### Rust core (extend `anipresence-core`, keep JNI-free)

- `normalize_title` v2: punctuation/case folding, season/part suffix stripping.
- `parse_episode(raw) -> (series, Option<episode>)`: handles `EP 12`, `S01E12`, `Episode 12`, `Title - 12`, decimal specials.
- `classify_media(package, metadata)`: audio vs video vs unknown (+confidence) — logic shared/testable without Android.
- `render_template(template, event, match)`: `{title} {episode} {artist} {album} {source}` substitution + Discord length truncation.
- `sync_decision(local, remote_progress, episode, fraction_watched, confidence)`: update only at ≥80–90% watched or on episode completion, never downgrade, never on low-confidence match. Unconfirmed matches go to a Room `MediaMapping` the user can confirm/correct in-app.

JNI boundary per `docs/jni.md`: one JSON-in/JSON-out call (`PlaybackEvent` JSON → decision JSON), `catch_unwind`, background dispatcher only.

### AniList (GraphQL, `https://graphql.anilist.co`)

- **Implicit grant** (mobile-recommended; no client secret, no refresh tokens, ~1-year token): open `https://anilist.co/api/v2/oauth/authorize?client_id=…&response_type=token` in a Custom Tab, redirect to a custom scheme (e.g. `anipresence://auth`) registered on the app, parse `access_token` from the URL **fragment**. Store encrypted (Keystore-backed), never log.
- Queries: `Media(search, format: ANIME)` for id/title/cover/`siteUrl`; `SaveMediaListEntry(mediaId, status: CURRENT, progress)` mutation is idempotent — check existing `mediaListEntry.progress` (cached) before writing, treat HTTP 429/graphQL `errors[]` with backoff.

### MyAnimeList (REST v2, `https://api.myanimelist.net/v2`)

- OAuth2 **authorization code + PKCE**, public client (no secret in APK): `code_verifier`/`code_challenge`, token exchange + rotating refresh token at `https://myanimelist.net/v1/oauth2/token`, single-flight refresh.
- `GET /anime?q=…&fields=main_picture,num_episodes,my_list_status` (fields are opt-in on MAL), then `PATCH /anime/{id}/my_list_status` (`status=watching`, `num_episodes_watched=N`, form-encoded) only when N increases.

### Orchestration (Kotlin)

```text
NotificationListener ─▶ PlaybackRepository (StateFlow<PlaybackEvent?>)
                            │
                            ├─▶ MatchService ──JNI(JSON)──▶ Rust core ─▶ MatchResult
                            ├─▶ SyncQueue (Room) ─▶ WorkManager ─▶ AniList / MAL clients
                            └─▶ PresenceFacade (debounce/dedupe/clear-on-stop)
                                    └──JNI──▶ C++ bridge ─▶ discordpp ─▶ Discord app (RPC)
```

Providers are independent toggles: one failing (offline/401) never blocks the other or presence; presence uses the best cached/confirmed match's cover+URL. Sync intents are coalesced per provider+media in Room and replayed with network constraints and exponential backoff; 401 stops retrying and flags re-auth.

## 5. Proposed app structure & build changes

```text
android/app/src/main/
├── AndroidManifest.xml            # NLS service, FGS(mediaPlayback), auth deep links, queries for Discord app
├── java/com/anipresence/
│   ├── AniPresenceApp.kt          # init, WorkManager config
│   ├── MainActivity.kt            # Compose UI (later phases): status, accounts, mappings, toggles
│   ├── detection/                 # MediaNotificationListenerService, PlaybackRepository, classifier glue
│   ├── presence/                  # PresenceFacade, NativeDiscordBridge (external funs), templates
│   ├── sync/                      # Room DB/queue, AniListClient, MalClient, token store
│   └── ui/ …
├── cpp/presence_bridge.cpp        # JNI → discordpp (DISCORDPP_IMPLEMENTATION here, RunCallbacks thread)
├── cpp/CMakeLists.txt             # find_package(discord_partner_sdk), Prefab, C++20
└── libs/discord_partner_sdk.aar   # downloaded from Developer Portal (Phase 0 policy)
rust/src/                          # + match.rs, episode.rs, classify.rs, jni.rs (bridge layer)
```

Build: version catalog (`libs.versions.toml`: Compose, Room, WorkManager, OkHttp, coroutines, serialization, `androidx.security`, `androidx.browser`), generate and commit the Gradle wrapper, `externalNativeBuild` CMake for the Discord bridge, a Gradle task invoking `cargo ndk` (or rustup targets) to place `libanipresence_core.so` into `jniLibs` per ABI (arm64-v8a, x86_64 emulator; trim the AAR's extra ABIs if size matters). Public client IDs (Discord app ID, AniList/MAL client IDs) come from local `gradle.properties` → `BuildConfig`; no secrets in the APK (AniList implicit, MAL PKCE public client, Discord unauthenticated).

## 6. Phased roadmap (each phase ends at a verifiable gate)

0. **Discord spike (go/no-go).** Create Portal app + enable Social SDK, download C++ SDK ≥1.10, upload one 1024×1024 asset, wire the `.aar`+Prefab+CMake bridge in a throwaway branch, publish a hardcoded `Watching`/`Listening` activity from a debug button, verify from a second Discord account (types, external-URL cover, buttons, timestamps, clear-on-stop), test in a plain Compose `ComponentActivity`, audit merged manifest + APK size/ABIs, confirm AAR redistribution/commit policy. *Fallback if unauthenticated RPC fails on real devices: authenticated linking (§2).*
1. **Detection only.** NLS + MediaSession repository; debug screen lists live sessions (Spotify, YouTube Music, Crunchyroll/browser, a local player). Classifier fixtures in Rust/Kotlin tests. No network, no Discord yet.
2. **Presence.** `PresenceFacade` debounce/clear logic + C++ bridge; fixed templates for unmatched anime/video and for music; uploaded generic/source assets. Errors (Discord app absent/not signed in) surface in UI, never crash.
3. **AniList.** Implicit OAuth, search cache, user-confirmed `MediaMapping`, `SaveMediaListEntry` via sync queue; matched presence uses AniList cover + button.
4. **MyAnimeList.** PKCE OAuth + refresh, search/details, `PATCH my_list_status`; providers verified independently.
5. **Polish.** Per-package overrides/ignore list, OEM/battery matrix (Samsung/Xiaomi), FGS + boot behaviour, Play/data-safety declarations (notification-access policy), privacy review (no notification content stored or logged).
6. **Backlog (not in MVP scope):** authenticated Discord linking, user-editable custom presence templates beyond the fixed anime/music templates, games/foreground-app presence.

## 7. Verification plan

- Rust: `cargo test` fixture tables from real player titles/metadata (sanitised samples); JNI instrumentation tests load both `.so`s on arm64 + x86_64.
- Kotlin unit tests: classifier rules, episode/template rendering + truncation, sync-decision thresholds, OAuth redirect/fragment parsing, debounce/dedupe (fake clock).
- Provider tests: recorded fixtures for AniList GraphQL (incl. `errors[]`, 429) and MAL (`fields=` omission, 401 refresh) — no live tokens in CI.
- Manual matrix: Spotify / YouTube Music / Apple Music / Crunchyroll / browser video / VLC local file; paused/buffering/seek behaviours; Discord-app-killed and signed-out cases; second-account visual check of buttons/assets/timestamps.
- Battery: callback-driven design; confirm no polling loops in code review + on-device idle drain spot-check.

## 8. Risks & open questions

- **SDK distribution:** the Social SDK download is Portal-gated; committing the `.aar` to the repo needs a licence/redistribution check (Phase 0 decides: commit vs. CI/local fetch). Krisp exclusion and ABI trimming control size.
- **Unauthenticated RPC preconditions:** Discord Android app installed, signed in, and its activity-sharing privacy setting enabled — the UI must detect/explain this state, and Phase 0 must confirm the exact gate.
- **Duplicate music presence:** if a user also runs Discord desktop Spotify presence, our `Listening` can conflict on profile — per-package toggle mitigates; default music presence **on** per scope decision.
- **Cover art:** external-URL assets over unauthenticated RPC and MAL/AniList CDN hotlinking must be proven in Phase 0/3; fallback = uploaded placeholder + entry button.
- **Browsers:** media-session titles are noisy (page titles); rely on user-confirmed mappings, never auto-sync MAL/AniList from a browser match alone.
- **OEM background limits:** notification-listener binding survives most kills, but FGS restart after reboot/force-stop cannot be guaranteed; document battery-whitelist guidance in-app.

## References

- Discord Social SDK on mobile — <https://docs.discord.com/developers/discord-social-sdk/core-concepts/mobile>
- Setting Rich Presence (incl. “without authentication”, Android ≥1.10) — <https://docs.discord.com/developers/discord-social-sdk/development-guides/setting-rich-presence>
- Account linking on mobile (future fallback) — <https://docs.discord.com/developers/discord-social-sdk/development-guides/account-linking-on-mobile>
- AniList auth (implicit grant for mobile) — <https://docs.anilist.co/guide/auth/>
- MAL API v2 / authorization — <https://myanimelist.net/apiconfig/references/api/v2>
