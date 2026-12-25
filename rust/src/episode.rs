//! Episode extraction from noisy media titles.
//!
//! Handles the shapes real players produce, e.g.
//! `Spy x Family S01E12`, `One Piece - atras Episode 1093`,
//! `Title EP 12`, `Title - 12 (1080p)`.

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EpisodeParse {
    pub series: String,
    pub season: Option<u32>,
    pub episode: u32,
}

/// ASCII-only lowercase (byte-length preserving, safe for slicing the input).
fn ascii_lower(s: &str) -> String {
    s.chars()
        .map(|c| {
            if c.is_ascii_uppercase() {
                c.to_ascii_lowercase()
            } else {
                c
            }
        })
        .collect()
}

fn clean_series(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    // Strip bracketed groups: "[Group] Title (2024)" -> "Title".
    while let Some(start) = s.find('[') {
        if let Some(end_rel) = s[start..].find(']') {
            s.replace_range(start..=start + end_rel, " ");
        } else {
            break;
        }
    }
    if let Some(paren) = s.find('(') {
        s.truncate(paren);
    }
    for tag in ["1080p", "720p", "480p", "2160p", "4k"] {
        let lower = ascii_lower(&s);
        if let Some(pos) = lower.rfind(tag) {
            let before_ok = pos == 0 || !s[..pos].chars().last().is_some_and(|c| c.is_alphanumeric());
            if before_ok {
                s.truncate(pos);
            }
        }
    }
    s.trim()
        .trim_end_matches(['-', '–', '—', ':', '|'])
        .trim()
        .to_string()
}

fn parse_num_at(lower: &str, mut i: usize) -> Option<(u32, usize)> {
    let bytes = lower.as_bytes();
    let start = i;
    let mut value: u32 = 0;
    while i < bytes.len() && bytes[i].is_ascii_digit() {
        value = value.saturating_mul(10).saturating_add(u32::from(bytes[i] - b'0'));
        i += 1;
    }
    if i == start || i - start > 4 {
        None
    } else {
        Some((value, i))
    }
}

/// Try `S01E12` / `S1E12` patterns.
fn parse_season_episode(raw: &str, lower: &str) -> Option<EpisodeParse> {
    let bytes = lower.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        let boundary = i == 0 || !bytes[i - 1].is_ascii_alphanumeric();
        if boundary && bytes[i] == b's' {
            if let Some((season, after_season)) = parse_num_at(lower, i + 1) {
                if after_season < bytes.len() && bytes[after_season] == b'e' {
                    if let Some((episode, _)) = parse_num_at(lower, after_season + 1) {
                        if episode > 0 {
                            let series = clean_series(&raw[..i]);
                            if !series.is_empty() {
                                return Some(EpisodeParse {
                                    series,
                                    season: Some(season),
                                    episode,
                                });
                            }
                        }
                    }
                }
            }
        }
        i += 1;
    }
    None
}

/// Try `Episode 12`, `EP12`, `Ep. 12`, `E12` (after a space), `#12`.
fn parse_marker_episode(raw: &str, lower: &str) -> Option<EpisodeParse> {
    let markers = ["episode", "ep.", "ep", "e#", "#"];
    for marker in markers {
        let mut search_from = 0;
        while let Some(rel) = lower[search_from..].find(marker) {
            let pos = search_from + rel;
            let before_ok = pos == 0
                || !lower.as_bytes()[pos - 1].is_ascii_alphanumeric();
            let mut idx = pos + marker.len();
            // Skip spaces, '#', '.', ':' between marker and number.
            while idx < lower.len()
                && matches!(lower.as_bytes()[idx], b' ' | b'#' | b'.' | b':')
            {
                idx += 1;
            }
            if before_ok {
                if let Some((episode, _)) = parse_num_at(lower, idx) {
                    if episode > 0 {
                        let series = clean_series(&raw[..pos]);
                        if !series.is_empty() {
                            return Some(EpisodeParse {
                                series,
                                season: None,
                                episode,
                            });
                        }
                    }
                }
            }
            search_from = pos + marker.len();
        }
    }
    None
}

/// Try trailing `- 12` / ` 12` at the very end of the title.
fn parse_trailing_episode(raw: &str) -> Option<EpisodeParse> {
    let trimmed = raw.trim();
    let no_end = trimmed
        .strip_suffix(" END")
        .or_else(|| trimmed.strip_suffix(" End"))
        .unwrap_or(trimmed)
        .trim_end();
    let mut digits_start = no_end.len();
    for (idx, ch) in no_end.char_indices().rev() {
        if ch.is_ascii_digit() {
            digits_start = idx;
        } else {
            break;
        }
    }
    let digits = &no_end[digits_start..];
    if digits.is_empty() || digits.len() > 4 || digits_start == 0 {
        return None;
    }
    let before = &no_end[..digits_start];
    let sep = before.trim_end();
    // Require a separator before the number so "1917" or "Title2" don't match.
    if sep.len() == before.len() && !before.ends_with(' ') && !before.ends_with('-') {
        return None;
    }
    let episode: u32 = digits.parse().ok()?;
    if episode == 0 {
        return None;
    }
    let series = clean_series(sep.trim_end_matches(['-', '–', '—']));
    if series.is_empty() || series.len() < 2 {
        return None;
    }
    // A lone trailing number right after another number is a year, not an episode.
    if series.chars().last().is_some_and(|c| c.is_ascii_digit()) {
        return None;
    }
    Some(EpisodeParse {
        series,
        season: None,
        episode,
    })
}

/// Extract `(series, season?, episode)` from a raw player title, if present.
pub fn parse_episode(raw: &str) -> Option<EpisodeParse> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let lower = ascii_lower(trimmed);
    parse_season_episode(trimmed, &lower)
        .or_else(|| parse_marker_episode(trimmed, &lower))
        .or_else(|| parse_trailing_episode(trimmed))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn season_episode_pattern() {
        let p = parse_episode("Spy x Family S01E12").unwrap();
        assert_eq!(p.series, "Spy x Family");
        assert_eq!(p.season, Some(1));
        assert_eq!(p.episode, 12);
    }

    #[test]
    fn episode_word_pattern() {
        let p = parse_episode("One Piece Episode 1093").unwrap();
        assert_eq!(p.series, "One Piece");
        assert_eq!(p.episode, 1093);
    }

    #[test]
    fn ep_abbreviation() {
        let p = parse_episode("Frieren EP 28").unwrap();
        assert_eq!(p.series, "Frieren");
        assert_eq!(p.episode, 28);
    }

    #[test]
    fn trailing_dash_number() {
        let p = parse_episode("Jujutsu Kaisen - 47").unwrap();
        assert_eq!(p.series, "Jujutsu Kaisen");
        assert_eq!(p.episode, 47);
    }

    #[test]
    fn quality_tags_are_stripped() {
        let p = parse_episode("[Group] Frieren Episode 5 (1080p)").unwrap();
        assert_eq!(p.episode, 5);
        assert!(p.series.contains("Frieren"), "series was {:?}", p.series);
    }

    #[test]
    fn plain_titles_do_not_match() {
        assert!(parse_episode("Spy x Family").is_none());
        assert!(parse_episode("1917").is_none());
        assert!(parse_episode("").is_none());
        assert!(parse_episode("   ").is_none());
    }

    #[test]
    fn track_titles_do_not_match() {
        // A bare track title with artist metadata must not invent an episode.
        assert!(parse_episode("Midnight City").is_none());
    }
}
