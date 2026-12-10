# Cross-cutting test assets

Shared fixtures (media metadata samples, API responses) and integration test
helpers live here. Unit tests stay next to the code they test:

- Rust: `rust/` (`cargo test`)
- Android: `android/app/src/test` (JVM) and `android/app/src/androidTest` (device)
