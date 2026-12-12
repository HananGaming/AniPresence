//! AniPresence core engine.
//!
//! This crate contains platform-agnostic logic shared by the Android app:
//! title normalization and matching, episode parsing, and sync decisions.
//! Android-specific code lives in `android/` and talks to this crate through
//! JNI (see `docs/jni.md`).
//!
//! Keep this crate free of Android or JNI types so it can be tested on the
//! host with `cargo test`. The JNI boundary lives in `jni_bridge`, compiled
//! only for Android targets.

#[cfg(target_os = "android")]
mod jni_bridge;

pub mod discord;
pub mod matching;
pub mod media;
pub mod presence;
pub mod sync;

/// Normalizes an anime title for matching.
///
/// Trims surrounding whitespace, collapses internal Unicode whitespace runs
/// to a single ASCII space, and applies Unicode lowercase conversion. The
/// result is idempotent. No punctuation removal or Unicode compatibility
/// normalization is performed.
pub fn normalize_title(raw: &str) -> String {
    // Build the whitespace-normalized form without collecting the words into
    // an intermediate Vec. Lowercase the complete string afterwards to retain
    // `str::to_lowercase`'s context-sensitive Unicode behavior.
    let mut whitespace_normalized = String::with_capacity(raw.len());
    let mut words = raw.split_whitespace();

    if let Some(first) = words.next() {
        whitespace_normalized.push_str(first);
    }
    for word in words {
        whitespace_normalized.push(' ');
        whitespace_normalized.push_str(word);
    }

    whitespace_normalized.to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn trims_and_collapses_whitespace() {
        assert_eq!(normalize_title("  Spy   x Family "), "spy x family");
        assert_eq!(
            normalize_title("\tAttack\non\u{3000}Titan\u{00a0}"),
            "attack on titan"
        );
    }

    #[test]
    fn converts_case_using_unicode_rules() {
        assert_eq!(
            normalize_title("Cowboy Bebop: THE MOVIE"),
            "cowboy bebop: the movie"
        );
        assert_eq!(normalize_title("ÄRIGATŌ"), "ärigatō");
    }

    #[test]
    fn preserves_japanese_text() {
        assert_eq!(
            normalize_title("  劇場版　呪術廻戦 0  "),
            "劇場版 呪術廻戦 0"
        );
        assert_eq!(normalize_title("進撃の巨人"), "進撃の巨人");
    }

    #[test]
    fn is_idempotent() {
        for raw in ["One Piece", "  ΟΣ　進撃の巨人\t", "  Spy   x Family "] {
            let once = normalize_title(raw);
            assert_eq!(normalize_title(&once), once);
        }
    }

    #[test]
    fn handles_empty_input() {
        assert_eq!(normalize_title(""), "");
        assert_eq!(normalize_title(" \t\n\u{3000} "), "");
    }
}
