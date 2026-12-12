//! Media metadata parsing for playback detection.
//!
//! Notification titles, media-session metadata and YouTube Music entries are
//! noisy: they mix release-group tags, resolutions, codecs and episode markers.
//! This module extracts a clean title plus an optional season/episode number.
//! It is platform-agnostic and has no dependencies.

/// Media metadata parsed from a notification or media session.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ParsedMedia {
    /// Cleaned title, possibly empty when nothing usable was provided.
    pub title: String,
    /// Episode number when one could be identified.
    pub episode: Option<u32>,
    /// Season number when one could be identified.
    pub season: Option<u32>,
}

/// Parses media metadata into a title and optional season/episode.
///
/// `artist` and `album` are used as fallbacks when `title` carries no usable
/// name. No network or Android APIs are involved.
pub fn parse_media(artist: Option<&str>, title: &str, album: Option<&str>) -> ParsedMedia {
    let raw = title.trim();
    let mut parsed = ParsedMedia {
        title: raw.to_owned(),
        ..ParsedMedia::default()
    };

    if raw.is_empty() {
        parsed.title = first_non_empty([artist, album]).unwrap_or_default();
        return parsed;
    }

    let mut chars: Vec<char> = raw.chars().collect();
    strip_leading_group_tags(&mut chars);
    strip_file_extension(&mut chars);

    let marker = find_episode_marker(&chars);
    if let Some(marker) = marker {
        parsed.episode = marker.episode;
        parsed.season = marker.season;
        chars.drain(marker.start..marker.end);
    }

    strip_quality_tags(&mut chars);
    strip_trailing_groups(&mut chars);

    let mut cleaned = chars.into_iter().collect::<String>();
    cleaned = cleanup_title(&cleaned);
    if cleaned.is_empty() {
        cleaned = first_non_empty([artist, album]).unwrap_or_default();
    }
    parsed.title = cleaned;
    parsed
}

fn first_non_empty<const N: usize>(values: [Option<&str>; N]) -> Option<String> {
    values
        .into_iter()
        .flatten()
        .map(str::trim)
        .find(|value| !value.is_empty())
        .map(str::to_owned)
}

/// Removes leading `[Group]` tags such as `[SubsPlease]`.
fn strip_leading_group_tags(chars: &mut Vec<char>) {
    loop {
        let start = chars.iter().position(|c| !c.is_whitespace()).unwrap_or(chars.len());
        if chars.get(start) != Some(&'[') {
            return;
        }
        let Some(end) = chars[start..].iter().position(|c| *c == ']') else {
            return;
        };
        chars.drain(..start + end + 1);
    }
}

/// Removes a trailing media file extension, if present.
fn strip_file_extension(chars: &mut Vec<char>) {
    const EXTENSIONS: &[&str] = &[".mkv", ".mp4", ".avi", ".webm", ".m4v"];
    let tail_start = chars.len().saturating_sub(5);
    let tail: String = chars[tail_start..].iter().collect::<String>().to_ascii_lowercase();
    for extension in EXTENSIONS {
        if tail.ends_with(extension) {
            let keep = chars.len() - extension.chars().count();
            chars.truncate(keep);
            return;
        }
    }
}

struct EpisodeMarker {
    episode: Option<u32>,
    season: Option<u32>,
    start: usize,
    end: usize,
}

/// Finds the first episode marker, preferring explicit forms over trailing
/// numbers. Markers are only accepted at word boundaries.
fn find_episode_marker(chars: &[char]) -> Option<EpisodeMarker> {
    find_season_episode(chars)
        .or_else(|| find_word_number(chars, &["episode", "ep", "e"]))
        .or_else(|| find_japanese_episode(chars))
        .or_else(|| find_trailing_number(chars))
}

fn find_season_episode(chars: &[char]) -> Option<EpisodeMarker> {
    for i in 0..chars.len() {
        if !is_word_start(chars, i) || !eq_ignore_ascii(chars[i], 's') {
            continue;
        }
        let Some((season, after_season)) = read_number(chars, i + 1) else {
            continue;
        };
        let mut j = after_season;
        while j < chars.len() && chars[j].is_whitespace() {
            j += 1;
        }
        if j < chars.len() && eq_ignore_ascii(chars[j], 'e') {
            if let Some((episode, end)) = read_number(chars, j + 1) {
                return Some(EpisodeMarker {
                    episode: Some(episode),
                    season: Some(season),
                    start: i,
                    end,
                });
            }
        }
    }
    None
}

fn find_word_number(chars: &[char], words: &[&str]) -> Option<EpisodeMarker> {
    for i in 0..chars.len() {
        if !is_word_start(chars, i) {
            continue;
        }
        for word in words {
            // Single-letter "e" must be followed by a separator or digits and
            // must not be part of a longer word such as "episode".
            if !matches_word(chars, i, word) {
                continue;
            }
            let mut j = i + word.chars().count();
            // Allow "Ep." / "Episode:" separators.
            while j < chars.len() && (chars[j] == '.' || chars[j] == ':' || chars[j] == '#') {
                j += 1;
            }
            while j < chars.len() && chars[j].is_whitespace() {
                j += 1;
            }
            if let Some((episode, end)) = read_number(chars, j) {
                // Reject years and resolutions for bare "e".
                if *word == "e" && is_year_or_resolution(chars, j, end) {
                    continue;
                }
                return Some(EpisodeMarker {
                    episode: Some(episode),
                    season: None,
                    start: i,
                    end,
                });
            }
        }
    }
    None
}

fn find_japanese_episode(chars: &[char]) -> Option<EpisodeMarker> {
    for i in 0..chars.len() {
        if chars[i] != '第' {
            continue;
        }
        if let Some((episode, number_end)) = read_number(chars, i + 1) {
            let mut end = number_end;
            if end < chars.len() && (chars[end] == '話' || chars[end] == '集' || chars[end] == '回') {
                end += 1;
            }
            return Some(EpisodeMarker {
                episode: Some(episode),
                season: None,
                start: i,
                end,
            });
        }
    }
    None
}

/// Finds a trailing `- 12`, `– 12` or ` 12` marker, ignoring years and
/// resolutions.
fn find_trailing_number(chars: &[char]) -> Option<EpisodeMarker> {
    // Ignore trailing release groups such as "[ABCD1234]" or "(1080p)".
    let mut end = chars.len();
    loop {
        while end > 0 && chars[end - 1].is_whitespace() {
            end -= 1;
        }
        let close = end.checked_sub(1).and_then(|index| match chars[index] {
            ']' => Some('['),
            ')' => Some('('),
            '}' => Some('{'),
            _ => None,
        });
        let Some(open) = close else { break };
        let Some(offset) = chars[..end - 1].iter().rposition(|c| *c == open) else {
            break;
        };
        end = offset;
    }
    let mut start = end;
    while start > 0 && chars[start - 1].is_whitespace() {
        start -= 1;
    }
    let digits_end = start;
    while start > 0 && chars[start - 1].is_ascii_digit() {
        start -= 1;
    }
    if start == digits_end {
        return None;
    }
    // Optional version suffix such as `12v2`.
    let mut number_end = digits_end;
    if number_end + 1 < end && eq_ignore_ascii(chars[number_end], 'v') {
        let mut k = number_end + 1;
        while k < end && chars[k].is_ascii_digit() {
            k += 1;
        }
        if k > number_end + 1 {
            number_end = k;
        }
    }
    if number_end != end {
        return None;
    }
    if is_year_or_resolution(chars, start, number_end) {
        return None;
    }
    let episode: String = chars[start..digits_end].iter().collect();
    let episode = episode.parse::<u32>().ok()?;
    if episode == 0 || episode > 5000 {
        return None;
    }
    // Require a separator before the number ("Title - 12", "Title: 12").
    // A bare trailing number is too ambiguous: it would turn "Mob Psycho 100"
    // into episode 100.
    let mut marker_start = start;
    while marker_start > 0 && chars[marker_start - 1].is_whitespace() {
        marker_start -= 1;
    }
    if marker_start > 0 && matches!(chars[marker_start - 1], '-' | '–' | '—' | '|' | ':') {
        marker_start -= 1;
    } else {
        return None;
    }
    Some(EpisodeMarker {
        episode: Some(episode),
        season: None,
        start: marker_start,
        end: number_end,
    })
}

fn is_year_or_resolution(chars: &[char], start: usize, end: usize) -> bool {
    let number: String = chars[start..end].iter().collect();
    let Ok(value) = number.parse::<u32>() else {
        return false;
    };
    if (1900..=2100).contains(&value) {
        return true;
    }
    let mut i = end;
    while i < chars.len() && chars[i].is_whitespace() {
        i += 1;
    }
    i < chars.len() && eq_ignore_ascii(chars[i], 'p')
}

fn read_number(chars: &[char], from: usize) -> Option<(u32, usize)> {
    let mut i = from;
    while i < chars.len() && chars[i].is_whitespace() {
        i += 1;
    }
    let start = i;
    while i < chars.len() && chars[i].is_ascii_digit() {
        i += 1;
    }
    if i == start || i - start > 4 {
        return None;
    }
    let value: String = chars[start..i].iter().collect();
    let value = value.parse::<u32>().ok()?;
    Some((value, i))
}

fn is_word_start(chars: &[char], i: usize) -> bool {
    i == 0 || !chars[i - 1].is_alphanumeric()
}

fn matches_word(chars: &[char], start: usize, word: &str) -> bool {
    let word_chars: Vec<char> = word.chars().collect();
    if start + word_chars.len() > chars.len() {
        return false;
    }
    for (offset, expected) in word_chars.iter().enumerate() {
        if !eq_ignore_ascii(chars[start + offset], *expected) {
            return false;
        }
    }
    let end = start + word_chars.len();
    end == chars.len() || !chars[end].is_alphanumeric()
}

fn eq_ignore_ascii(a: char, b: char) -> bool {
    a.to_ascii_lowercase() == b.to_ascii_lowercase()
}

/// Removes bracketed or parenthesised quality/codec tags.
fn strip_quality_tags(chars: &mut Vec<char>) {
    const HINTS: &[&str] = &[
        "1080", "720", "480", "2160", "1440", "x264", "x265", "h264", "h265", "hevc",
        "web-dl", "webrip", "web", "bluray", "blu-ray", "bd", "aac", "flac", "opus",
        "sub", "multi", "dual", "batch", "repack", "10bit", "8bit", "hdr", "dvd",
        "hindi", "eng", "jpn", "uncensored",
    ];
    let mut i = 0;
    while i < chars.len() {
        let close = match chars[i] {
            '[' => ']',
            '(' => ')',
            '{' => '}',
            _ => {
                i += 1;
                continue;
            }
        };
        let Some(offset) = chars[i..].iter().position(|c| *c == close) else {
            i += 1;
            continue;
        };
        let end = i + offset;
        let inner: String = chars[i + 1..end].iter().collect();
        let inner_lower = inner.to_ascii_lowercase();
        let is_quality = inner_lower.is_empty()
            || HINTS.iter().any(|hint| inner_lower.contains(hint))
            || inner_lower.chars().all(|c| c.is_ascii_digit() || c.is_whitespace());
        if is_quality {
            chars.drain(i..=end);
        } else {
            i = end + 1;
        }
    }
}

/// Removes trailing bracketed groups such as release hashes.
fn strip_trailing_groups(chars: &mut Vec<char>) {
    loop {
        while chars.last().is_some_and(|c| c.is_whitespace()) {
            chars.pop();
        }
        let Some(&last) = chars.last() else { return };
        let open = match last {
            ']' => '[',
            ')' => '(',
            '}' => '{',
            _ => return,
        };
        let Some(offset) = chars[..chars.len() - 1].iter().rposition(|c| *c == open) else {
            return;
        };
        chars.truncate(offset);
    }
}

fn cleanup_title(raw: &str) -> String {
    let mut title = raw.replace(['_', '\u{3000}'], " ");
    // Drop file extensions.
    for extension in [".mkv", ".mp4", ".avi", ".webm", ".m4v"] {
        if title.to_ascii_lowercase().ends_with(extension) {
            let len = title.len() - extension.len();
            title.truncate(len);
            break;
        }
    }
    let title = title
        .trim_matches(|c: char| {
            c.is_whitespace() || matches!(c, '-' | '–' | '—' | '|' | ':' | '.' | ',')
        })
        .to_owned();
    title.split_whitespace().collect::<Vec<_>>().join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_release_style_titles() {
        let parsed = parse_media(
            None,
            "[SubsPlease] Sousou no Frieren - 12 (1080p) [ABCD1234].mkv",
            None,
        );
        assert_eq!(parsed.title, "Sousou no Frieren");
        assert_eq!(parsed.episode, Some(12));
    }

    #[test]
    fn parses_season_episode_notation() {
        let parsed = parse_media(None, "One Piece S02E05", None);
        assert_eq!(parsed.title, "One Piece");
        assert_eq!(parsed.season, Some(2));
        assert_eq!(parsed.episode, Some(5));
    }

    #[test]
    fn parses_word_episode_notation() {
        let parsed = parse_media(None, "Attack on Titan Episode 7", None);
        assert_eq!(parsed.title, "Attack on Titan");
        assert_eq!(parsed.episode, Some(7));
    }

    #[test]
    fn parses_japanese_episode_marker() {
        let parsed = parse_media(None, "進撃の巨人 第12話", None);
        assert_eq!(parsed.title, "進撃の巨人");
        assert_eq!(parsed.episode, Some(12));
    }

    #[test]
    fn does_not_treat_years_as_episodes() {
        let parsed = parse_media(None, "Jujutsu Kaisen (2019)", None);
        assert_eq!(parsed.episode, None);
        assert!(parsed.title.contains("Jujutsu Kaisen"));
    }

    #[test]
    fn falls_back_to_artist_when_title_is_empty() {
        let parsed = parse_media(Some("Eve"), "  ", None);
        assert_eq!(parsed.title, "Eve");
        assert_eq!(parsed.episode, None);
    }

    #[test]
    fn keeps_music_titles_intact() {
        let parsed = parse_media(Some("Official HIGE DANdism"), "Pretender", Some("Traveler"));
        assert_eq!(parsed.title, "Pretender");
        assert_eq!(parsed.episode, None);
    }
}
