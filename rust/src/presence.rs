//! Rich-presence content generation.
//!
//! Produces Discord-compatible activity fields. Transport (Discord IPC or the
//! Social SDK) lives in the platform layer; this module only formats content
//! and enforces Discord's field limits.

/// Maximum length of a Discord activity string field, in Unicode characters.
pub const MAX_FIELD_CHARS: usize = 128;

/// Discord activity fields for the current media.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct Presence {
    /// First activity line, usually the title.
    pub details: String,
    /// Second activity line, usually the episode or artist.
    pub state: Option<String>,
    /// Hover text for the large image.
    pub large_text: Option<String>,
    /// Unix start timestamp for the elapsed-time counter.
    pub start_timestamp: Option<i64>,
}

/// Presence for anime playback.
pub fn anime_presence(
    title: &str,
    episode: Option<u32>,
    total: Option<u32>,
    paused: bool,
    started_at: Option<i64>,
) -> Presence {
    let details = truncate(title.trim(), MAX_FIELD_CHARS);
    let details = if details.is_empty() {
        "Anime".to_owned()
    } else {
        details
    };

    let mut state = match (episode, total) {
        (Some(episode), Some(total)) if total > 0 => format!("Episode {episode} of {total}"),
        (Some(episode), _) => format!("Episode {episode}"),
        _ => "Watching".to_owned(),
    };
    if paused {
        state = format!("Paused · {state}");
    }

    Presence {
        details,
        state: Some(truncate(&state, MAX_FIELD_CHARS)),
        large_text: Some("AniPresence".to_owned()),
        start_timestamp: if paused { None } else { started_at },
    }
}

/// Presence for music playback (for example YouTube Music).
pub fn music_presence(
    track: &str,
    artist: Option<&str>,
    paused: bool,
    started_at: Option<i64>,
) -> Presence {
    let details = truncate(track.trim(), MAX_FIELD_CHARS);
    let details = if details.is_empty() {
        "Music".to_owned()
    } else {
        details
    };

    let artist = artist.map(str::trim).filter(|artist| !artist.is_empty());
    let mut state = artist.unwrap_or("Listening").to_owned();
    if paused {
        state = format!("Paused · {state}");
    }

    Presence {
        details,
        state: Some(truncate(&state, MAX_FIELD_CHARS)),
        large_text: Some("YouTube Music".to_owned()),
        start_timestamp: if paused { None } else { started_at },
    }
}

/// Truncates to at most `limit` characters on a char boundary.
fn truncate(value: &str, limit: usize) -> String {
    if value.chars().count() <= limit {
        return value.to_owned();
    }
    let mut result: String = value.chars().take(limit.saturating_sub(1)).collect();
    result.push('…');
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn anime_presence_includes_episode_progress() {
        let presence = anime_presence("Frieren", Some(5), Some(28), false, Some(1000));
        assert_eq!(presence.details, "Frieren");
        assert_eq!(presence.state.as_deref(), Some("Episode 5 of 28"));
        assert_eq!(presence.start_timestamp, Some(1000));
    }

    #[test]
    fn paused_anime_drops_timestamp_and_marks_state() {
        let presence = anime_presence("Frieren", Some(5), None, true, Some(1000));
        assert_eq!(presence.state.as_deref(), Some("Paused · Episode 5"));
        assert_eq!(presence.start_timestamp, None);
    }

    #[test]
    fn missing_title_falls_back() {
        let presence = anime_presence("   ", None, None, false, None);
        assert_eq!(presence.details, "Anime");
        assert_eq!(presence.state.as_deref(), Some("Watching"));
    }

    #[test]
    fn music_presence_uses_artist_as_state() {
        let presence = music_presence("Pretender", Some("Official HIGE DANdism"), false, None);
        assert_eq!(presence.details, "Pretender");
        assert_eq!(presence.state.as_deref(), Some("Official HIGE DANdism"));
        assert_eq!(presence.large_text.as_deref(), Some("YouTube Music"));
    }

    #[test]
    fn long_fields_are_truncated_on_char_boundaries() {
        let title = "あ".repeat(200);
        let presence = anime_presence(&title, None, None, false, None);
        assert_eq!(presence.details.chars().count(), MAX_FIELD_CHARS);
        assert!(presence.details.ends_with('…'));
    }
}
