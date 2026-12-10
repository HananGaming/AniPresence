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
    init {
        System.loadLibrary("anipresence_core")
    }

    external fun normalizeTitle(input: String): String
}
```

- Load the library once and handle `UnsatisfiedLinkError` (missing ABI/library).
- Prefer primitives, strings and byte arrays. For structured data use a documented schema (JSON or protobuf).

## Rust side

```rust
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;

#[no_mangle]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_normalizeTitle(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let input: String = env.get_string(&input).map(Into::into).unwrap_or_default();
        anipresence_core::normalize_title(&input)
    }));

    match result {
        Ok(value) => env
            .new_string(value)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => {
            let _ = env.throw_new("java/lang/RuntimeException", "panic in normalizeTitle");
            std::ptr::null_mut()
        }
    }
}
```

Notes:
- Symbol format: `Java_<package>_<class>_<method>` with JNI name escaping.
- The crate produces `libanipresence_core.so` (`crate-type = ["cdylib"]`) and must match `System.loadLibrary("anipresence_core")`.
- The `jni` crate dependency will be added when the bridge is implemented; pin a version and verify its docs: https://docs.rs/jni/

## Data mapping

| Kotlin          | Rust / JNI                    |
| --------------- | ----------------------------- |
| `String`        | `JString` → `String`          |
| `Int` / `Long`  | `jint` / `jlong`              |
| `Boolean`       | `jboolean`                    |
| `ByteArray`     | `jbyteArray`                  |
| complex objects | JSON string or byte payload   |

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
