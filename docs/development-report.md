# Development Report

Updated per milestone. Verified results only; unverified items are labelled.

## Environment

| Capability | Status |
| --- | --- |
| `:app:compileDebugKotlin` (Gradle 9.6, AGP 9.5.3, JDK 17) | Verified working offline |
| Rust host tests | Works via a host-only workaround (sandboxed toolchain), see notes |
| JVM unit test execution | Blocked locally: sandbox rejects absolute paths for `aapt2`; no network to repair |
| Android APK assembly | Blocked locally: no Android Rust targets installed and no network |
| Android device / emulator | Not available |
| GitHub push | Blocked: no credentials and no shell network access |

## Milestones

### M1 - Rust core engine (completed)

- Added `media`, `matching`, `sync`, `presence` modules and the JNI bridge for
  every core function, with the wire format in `docs/jni.md`.
- Kotlin: `NativeWire`, `RustCore` (main-safe wrapper with typed results) and
  the extended `AniPresenceNative` bridge.
- Tests: 33 Rust host tests pass. Kotlin main sources compile
  (`:app:compileDebugKotlin`). JVM tests were written but cannot run locally
  (sandbox `aapt2` limitation); CI runs them.
- Not exercised locally: JNI crossing (requires a device/emulator and the
  cross-compiled library).

