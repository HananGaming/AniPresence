# AGENTS.md - AniPresence

Instructions for AI coding agents working in this repository.

## Project

AniPresence is an Android app (Kotlin) with a Rust core engine connected via JNI. It detects anime playback on the device and syncs progress to AniList and MyAnimeList, with optional Discord Rich Presence.

## Layout

- `android/` - Android application (Kotlin, Gradle). Gradle root is `android/`.
- `rust/` - Rust core engine (`anipresence-core`, `libanipresence_core.so`).
- `docs/` - Architecture, JNI and API integration documentation.
- `tests/` - Cross-cutting test assets.
- `.github/workflows/` - CI.

## Rules

- Keep Android-specific concerns (services, permissions, notifications, UI, system callbacks) in Kotlin.
- Keep reusable, platform-agnostic logic in Rust. Communicate only through JNI (see `docs/jni.md`).
- Do not replace Kotlin or Rust with React Native, Flutter or Expo.
- Never commit secrets: API keys, OAuth tokens, passwords, keystores or signing configs. Use local, ignored configuration files.
- Verify API behavior against official documentation:
  - AniList: https://docs.anilist.co/
  - MyAnimeList: https://myanimelist.net/apiconfig/references/api/v2
- Respect Android background execution limits and battery efficiency.
- Prefer current, non-deprecated Android APIs; check `android/gradle.properties` and build files before changing versions.
- Never claim a build or test succeeded without running it and checking the result.

## Build & test

```bash
cd rust && cargo fmt --check && cargo clippy -- -D warnings && cargo test
cd android && gradle :app:assembleDebug
```

If a required toolchain is unavailable in the environment, report that honestly instead of skipping silently.
