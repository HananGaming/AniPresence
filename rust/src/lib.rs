//! AniPresence core engine.
//!
//! Platform-agnostic logic shared by the Android app: title normalization,
//! episode extraction, media classification (anime vs music vs video),
//! presence text rendering, and sync decisions. Android-specific code lives
//! in `android/` and talks to this crate through JNI (see `docs/jni.md`).
//!
//! Keep this crate free of Android or JNI types in the core modules so it
//! can be tested on the host with `cargo test`. The `jni` module is the
//! single thin boundary layer, enabled with `--features jni`.

pub mod classify;
pub mod decision;
pub mod episode;
pub mod template;

#[cfg(feature = "jni")]
mod jni_bridge;

/// Normalizes a title for matching: lowercase, punctuation becomes
/// whitespace, internal whitespace runs collapse to a single space.
/// Idempotent.
pub fn normalize_title(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    for ch in raw.chars() {
        if ch.is_alphanumeric() {
            out.extend(ch.to_lowercase());
        } else {
            out.push(' ');
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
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

    #[test]
    fn punctuation_becomes_space() {
        assert_eq!(
            normalize_title("Re:Zero - Starting Life"),
            "re zero starting life"
        );
        assert_eq!(normalize_title("K-On!!"), "k on");
    }
}
