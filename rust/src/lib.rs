//! AniPresence core engine.
//!
//! This crate contains platform-agnostic logic shared by the Android app:
//! title normalization and matching, episode parsing, and sync decisions.
//! Android-specific code lives in `android/` and talks to this crate through
//! JNI (see `docs/jni.md`).
//!
//! Keep this crate free of Android or JNI types so it can be tested on the
//! host with `cargo test`.

/// Normalizes an anime title for matching.
///
/// Trims surrounding whitespace, lowercases, and collapses internal
/// whitespace runs to a single space. The result is idempotent.
pub fn normalize_title(raw: &str) -> String {
    raw.split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn trims_and_collapses_whitespace() {
        assert_eq!(normalize_title("  Spy   x Family "), "spy x family");
    }

    #[test]
    fn is_idempotent() {
        let once = normalize_title("One Piece");
        assert_eq!(normalize_title(&once), once);
    }

    #[test]
    fn handles_empty_input() {
        assert_eq!(normalize_title(""), "");
        assert_eq!(normalize_title("   "), "");
    }
}
