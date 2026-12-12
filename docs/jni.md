# JNI Bridge (Kotlin ↔ Rust)

## Goal

A small, stable, safe boundary between the Android app (Kotlin) and the Rust core engine. JNI functions should only translate data and call pure Rust logic.

## Principles

- **Thin boundary** - no business logic in JNI functions.
- **Stable names** - Kotlin `external` declarations must match Rust JNI symbols.
- **No panics across JNI** - catch and map to Java exceptions or structured errors.
- **No blocking on the main thread** - Kotlin dispatches to a background dispatcher before calling native code.
- **Explicit ownership** - document who allocates/frees strings and buffers.

## Kotlin side

```kotlin
package com.anipresence.core

object AniPresenceNative {
    private var loaded = false

    init {
        // A missing ABI/library must not crash the app.
        loaded = try {
            System.loadLibrary("anipresence_core")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun normalizeTitle(input: String): String? =
        if (loaded) nativeNormalizeTitle(input) else null

    // Instance method of the object: JNI receives a jobject, not a jclass.
    private external fun nativeNormalizeTitle(input: String): String
}
```

- Load the library once and handle `UnsatisfiedLinkError` (missing ABI/library).
- Prefer primitives, strings and byte arrays. For structured data use a documented schema (JSON or protobuf).
- `object` members are instance methods. For a `jclass` second argument, use a top-level function or `@JvmStatic` in a companion object.

## Rust side

The bridge lives in `rust/src/jni_bridge.rs` and is compiled for Android only
(`#[cfg(target_os = "android")]`). It targets the current `jni` crate API
(`jni = "0.22"`, verified on <https://docs.rs/jni/>):

```rust
use jni::objects::{JObject, JString};
use jni::EnvUnowned;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeNormalizeTitle<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    input: JString<'caller>,
) -> JString<'caller> {
    // with_env attaches the thread and guards the closure against panics.
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let input = input.try_to_string(env)?;
        JString::from_str(env, crate::normalize_title(&input))
    });

    // Maps errors and panics to a Java RuntimeException (or a default value).
    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}
```

Notes:
- Symbol format: `Java_<package>_<class>_<method>` with JNI name escaping. Overloaded native methods require the long mangled form; avoid overloads.
- Do not call JNI before `EnvUnowned::with_env`; it initializes the crate and establishes the thread attachment for the call.
- The crate produces `libanipresence_core.so` (`crate-type = ["cdylib"]`) and must match `System.loadLibrary("anipresence_core")`.
- The dependency is Android-only:
  ```toml
  [target.'cfg(target_os = "android")'.dependencies]
  jni = "0.22"
  ```
- Cross-compile with `rust/build-android.sh` (requires NDK and the Rust Android targets).


## Data mapping

| Kotlin          | Rust / JNI                    |
| --------------- | ----------------------------- |
| `String`        | `JString` → `String`          |
| `Int` / `Long`  | `jint` / `jlong`              |
| `Boolean`       | `jboolean`                    |
| `ByteArray`     | `jbyteArray`                  |
| complex objects | JSON string or byte payload   |

## Wire formats

Structured results are encoded as strings with the ASCII unit separator
(`\u001F`, one field separator) so the JNI surface stays primitive. Empty
fields mean "unknown". Kotlin parses them in `NativeWire`.

| Kotlin external | Rust return fields |
| --- | --- |
| `nativeNormalizeTitle(input)` | `title` |
| `nativeParseMedia(title, artist, album)` | `title`, `episode`, `season` |
| `nativeMatchTitle(query, candidates)` | `index`, `score` (`index = -1` when nothing matches; candidates are newline-separated) |
| `nativeDecideProgress(progress, total, status, detected, autoComplete)` | `action` (`none`/`update`), `episode`, `status` |
| `nativeAnimePresence(title, episode, total, paused, startedAt)` | `details`, `state`, `largeText`, `startTimestamp` |
| `nativeMusicPresence(track, artist, paused, startedAt)` | `details`, `state`, `largeText`, `startTimestamp` |
| `nativeDiscordHandshake(clientId)` | JSON payload (not field-separated) |
| `nativeDiscordSetActivity(details, state, largeText, startTimestamp, pid, nonce)` | JSON payload |
| `nativeDiscordClearActivity(pid, nonce)` | JSON payload |

Sentinels: `episode = -1`, `total = -1`, `startedAt = -1` mean unknown.
`progress = -1` means the entry has no provider-side progress yet. Callers
must strip newlines and `\u001F` from free-form titles before packing
candidates.

## Error handling

- Rust core: `Result<T, CoreError>` with typed domain errors.
- JNI: map errors to Java exceptions (e.g. `IllegalArgumentException`, `IllegalStateException`) or a structured result, consistently across all functions.
- Never include tokens or personal data in error messages.

## Threading and lifetime rules

- `JNIEnv` is thread-local: never store it or pass it across threads.
- Don't call back into Kotlin from arbitrary Rust threads unless explicitly attached and designed.
- Prefer one-way calls: Kotlin → Rust → return value.
- Release local references in loops (local frames).

## Testing

- Host: `cargo test` for core logic (no JNI types).
- Device/emulator: instrumentation tests that load the `.so` and exercise the bridge.
- Verify ABIs: `arm64-v8a` (devices), `x86_64` (emulator).
- Debug native crashes with `adb logcat` + `ndk-stack`.

See `android-build-qa` skill references for build and test procedures.

## References

- Android JNI tips: https://developer.android.com/training/articles/perf-jni
- JNI specification: https://docs.oracle.com/javase/8/docs/technotes/guides/jni/spec/jniTOC.html
- `jni` crate: https://docs.rs/jni/
- Android NDK: https://developer.android.com/ndk/guides
