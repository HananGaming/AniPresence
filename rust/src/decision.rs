//! Sync decisions: when (and whether) playing an episode should write
//! progress to AniList/MAL. Pure function — easy to test exhaustively.
//!
//! Rules: never downgrade, only mark an episode watched once playback
//! reaches >= 80% of its duration, and only on a confident or
//! user-confirmed match.

/// Fraction of the episode already played, clamped to `0.0..=1.0`.
/// Unknown/zero duration yields `0.0` (never sync on unknown length).
pub fn fraction_watched(position_ms: i64, duration_ms: i64) -> f64 {
    if duration_ms <= 0 || position_ms <= 0 {
        return 0.0;
    }
    (position_ms as f64 / duration_ms as f64).clamp(0.0, 1.0)
}

/// Should episode progress now be written to the providers?
pub fn should_sync(
    current_remote_progress: u32,
    episode: u32,
    fraction: f64,
    confidence: f64,
    user_confirmed: bool,
) -> bool {
    if episode == 0 || episode <= current_remote_progress {
        return false; // never downgrade / never re-send the same progress
    }
    let confidence_ok = confidence >= 0.8;
    if !user_confirmed && !confidence_ok {
        return false; // low-confidence auto-match: presence only, no writes
    }
    fraction.is_finite() && fraction >= 0.8
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn syncs_at_eighty_percent() {
        assert!(should_sync(11, 12, 0.8, 0.9, false));
        assert!(should_sync(11, 12, 1.0, 0.9, false));
    }

    #[test]
    fn does_not_sync_early() {
        assert!(!should_sync(11, 12, 0.5, 0.9, false));
        assert!(!should_sync(11, 12, 0.79, 0.9, false));
    }

    #[test]
    fn never_downgrades() {
        assert!(!should_sync(12, 12, 1.0, 0.9, false));
        assert!(!should_sync(13, 12, 1.0, 0.9, false));
    }

    #[test]
    fn low_confidence_needs_confirmation() {
        assert!(!should_sync(0, 1, 1.0, 0.5, false));
        assert!(should_sync(0, 1, 1.0, 0.5, true));
    }

    #[test]
    fn nan_fraction_never_syncs() {
        assert!(!should_sync(0, 1, f64::NAN, 0.9, false));
    }

    #[test]
    fn fraction_math() {
        assert_eq!(fraction_watched(50, 100), 0.5);
        assert_eq!(fraction_watched(0, 100), 0.0);
        assert_eq!(fraction_watched(10, 0), 0.0);
        assert_eq!(fraction_watched(200, 100), 1.0);
    }
}
