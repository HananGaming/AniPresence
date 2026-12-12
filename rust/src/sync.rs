//! Progress synchronization decisions.
//!
//! The core decides *whether* a detected episode should be pushed to a
//! provider and what the resulting entry state is. Network calls stay in the
//! Android layer.

/// Provider entry status, mirroring AniList/MyAnimeList media list statuses.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EntryStatus {
    Planning,
    Watching,
    Completed,
    Paused,
    Dropped,
    Repeating,
}

impl EntryStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            EntryStatus::Planning => "planning",
            EntryStatus::Watching => "watching",
            EntryStatus::Completed => "completed",
            EntryStatus::Paused => "paused",
            EntryStatus::Dropped => "dropped",
            EntryStatus::Repeating => "repeating",
        }
    }

    pub fn parse(value: &str) -> Option<Self> {
        match value.trim().to_ascii_lowercase().as_str() {
            "planning" => Some(EntryStatus::Planning),
            "watching" | "current" => Some(EntryStatus::Watching),
            "completed" => Some(EntryStatus::Completed),
            "paused" => Some(EntryStatus::Paused),
            "dropped" => Some(EntryStatus::Dropped),
            "repeating" => Some(EntryStatus::Repeating),
            _ => None,
        }
    }
}

/// Current provider-side progress for one entry.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ProgressState {
    pub episode: u32,
    pub total_episodes: Option<u32>,
    pub status: EntryStatus,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SyncAction {
    None,
    Update,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SyncDecision {
    pub action: SyncAction,
    pub episode: u32,
    pub status: EntryStatus,
}

/// Decides the next progress update for a detected episode.
///
/// Rules:
/// - Progress only moves forward; an already-watched episode is a no-op.
/// - A completed entry is not reopened unless a later episode is detected.
/// - With `auto_complete`, reaching the known total marks the entry completed.
/// - Progress is clamped to the known total so providers never reject it.
pub fn decide_progress(
    current: Option<ProgressState>,
    detected_episode: u32,
    auto_complete: bool,
) -> SyncDecision {
    if detected_episode == 0 {
        return SyncDecision {
            action: SyncAction::None,
            episode: current.map(|state| state.episode).unwrap_or(0),
            status: current.map(|state| state.status).unwrap_or(EntryStatus::Watching),
        };
    }

    let Some(current) = current else {
        return SyncDecision {
            action: SyncAction::Update,
            episode: detected_episode,
            status: EntryStatus::Watching,
        };
    };

    let effective = current
        .total_episodes
        .map(|total| detected_episode.min(total))
        .unwrap_or(detected_episode);

    if current.status == EntryStatus::Completed && effective <= current.episode {
        return SyncDecision {
            action: SyncAction::None,
            episode: current.episode,
            status: current.status,
        };
    }

    if effective <= current.episode {
        return SyncDecision {
            action: SyncAction::None,
            episode: current.episode,
            status: current.status,
        };
    }

    let reached_end = current
        .total_episodes
        .map(|total| auto_complete && effective >= total)
        .unwrap_or(false);
    if reached_end {
        return SyncDecision {
            action: SyncAction::Update,
            episode: current.total_episodes.unwrap_or(effective),
            status: EntryStatus::Completed,
        };
    }

    let status = match current.status {
        EntryStatus::Planning | EntryStatus::Paused | EntryStatus::Dropped => {
            EntryStatus::Watching
        }
        other => other,
    };

    SyncDecision {
        action: SyncAction::Update,
        episode: effective,
        status,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn state(episode: u32, total: Option<u32>, status: EntryStatus) -> ProgressState {
        ProgressState {
            episode,
            total_episodes: total,
            status,
        }
    }

    #[test]
    fn first_detection_starts_watching() {
        let decision = decide_progress(None, 3, false);
        assert_eq!(decision.action, SyncAction::Update);
        assert_eq!(decision.episode, 3);
        assert_eq!(decision.status, EntryStatus::Watching);
    }

    #[test]
    fn duplicate_episode_is_ignored() {
        let decision = decide_progress(Some(state(5, Some(12), EntryStatus::Watching)), 5, false);
        assert_eq!(decision.action, SyncAction::None);
        assert_eq!(decision.episode, 5);
    }

    #[test]
    fn backwards_detection_is_ignored() {
        let decision = decide_progress(Some(state(5, Some(12), EntryStatus::Watching)), 2, false);
        assert_eq!(decision.action, SyncAction::None);
    }

    #[test]
    fn forward_progress_updates() {
        let decision = decide_progress(Some(state(5, Some(12), EntryStatus::Watching)), 6, false);
        assert_eq!(decision.action, SyncAction::Update);
        assert_eq!(decision.episode, 6);
        assert_eq!(decision.status, EntryStatus::Watching);
    }

    #[test]
    fn auto_complete_marks_completed_at_total() {
        let decision = decide_progress(Some(state(11, Some(12), EntryStatus::Watching)), 12, true);
        assert_eq!(decision.action, SyncAction::Update);
        assert_eq!(decision.episode, 12);
        assert_eq!(decision.status, EntryStatus::Completed);
    }

    #[test]
    fn without_auto_complete_entry_stays_watching() {
        let decision = decide_progress(Some(state(11, Some(12), EntryStatus::Watching)), 12, false);
        assert_eq!(decision.status, EntryStatus::Watching);
    }

    #[test]
    fn completed_entry_is_not_reopened_by_lower_episode() {
        let decision = decide_progress(Some(state(12, Some(12), EntryStatus::Completed)), 12, true);
        assert_eq!(decision.action, SyncAction::None);
        assert_eq!(decision.status, EntryStatus::Completed);
    }

    #[test]
    fn progress_is_clamped_to_total() {
        let decision = decide_progress(Some(state(10, Some(12), EntryStatus::Watching)), 99, false);
        assert_eq!(decision.episode, 12);
    }

    #[test]
    fn paused_entry_resumes_watching() {
        let decision = decide_progress(Some(state(4, None, EntryStatus::Paused)), 5, false);
        assert_eq!(decision.status, EntryStatus::Watching);
    }

    #[test]
    fn status_round_trips_through_strings() {
        for status in [
            EntryStatus::Planning,
            EntryStatus::Watching,
            EntryStatus::Completed,
            EntryStatus::Paused,
            EntryStatus::Dropped,
            EntryStatus::Repeating,
        ] {
            assert_eq!(EntryStatus::parse(status.as_str()), Some(status));
        }
        assert_eq!(EntryStatus::parse("bogus"), None);
    }
}
