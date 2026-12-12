//! Title matching between detected media and provider catalog entries.
//!
//! Scores are integers in `0..=100` so they can cross the JNI boundary without
//! floating-point ambiguity. The heuristics are deterministic and depend only
//! on the inputs.

/// Minimum score considered a usable automatic match.
pub const MATCH_THRESHOLD: u32 = 55;

/// Normalizes a title for comparison: lowercase, punctuation removed, common
/// release/season noise dropped, whitespace collapsed.
pub fn normalize_for_match(raw: &str) -> String {
    let mut normalized = String::with_capacity(raw.len());
    let mut last_was_space = true;
    for ch in raw.chars() {
        if ch.is_alphanumeric() {
            for lower in ch.to_lowercase() {
                normalized.push(lower);
            }
            last_was_space = false;
        } else if !last_was_space {
            normalized.push(' ');
            last_was_space = true;
        }
    }
    let normalized = normalized.trim().to_owned();
    // Drop a trailing year: "jujutsu kaisen 2019" -> "jujutsu kaisen".
    let without_year = normalized
        .rsplit_once(' ')
        .filter(|(_, tail)| {
            tail.len() == 4 && (tail.starts_with('1') || tail.starts_with("20"))
        })
        .map(|(head, _)| head.to_owned())
        .unwrap_or(normalized);
    without_year.trim().to_owned()
}

/// Scores how well `candidate` matches `query` (0 = unrelated, 100 = equal).
pub fn score_titles(query: &str, candidate: &str) -> u32 {
    let query = normalize_for_match(query);
    let candidate = normalize_for_match(candidate);
    if query.is_empty() || candidate.is_empty() {
        return 0;
    }
    if query == candidate {
        return 100;
    }

    let prefix_score = if candidate.starts_with(&query) || query.starts_with(&candidate) {
        let (shorter, longer) = if query.len() <= candidate.len() {
            (query.len(), candidate.len())
        } else {
            (candidate.len(), query.len())
        };
        // 60..=90 depending on how much of the longer title is covered.
        Some(60 + ((shorter as u32 * 30) / longer.max(1) as u32))
    } else {
        None
    };

    let token_score = token_jaccard(&query, &candidate) * 90 / 100;
    let dice_score = bigram_dice(&query, &candidate) * 85 / 100;

    prefix_score
        .unwrap_or(0)
        .max(token_score)
        .max(dice_score)
}

fn token_jaccard(a: &str, b: &str) -> u32 {
    let a_tokens: Vec<&str> = a.split_whitespace().collect();
    let b_tokens: Vec<&str> = b.split_whitespace().collect();
    if a_tokens.is_empty() || b_tokens.is_empty() {
        return 0;
    }
    let mut intersection = 0usize;
    let mut used = vec![false; b_tokens.len()];
    for token in &a_tokens {
        for (index, other) in b_tokens.iter().enumerate() {
            if !used[index] && token == other {
                used[index] = true;
                intersection += 1;
                break;
            }
        }
    }
    let union = a_tokens.len() + b_tokens.len() - intersection;
    ((intersection * 100) / union) as u32
}

fn bigram_dice(a: &str, b: &str) -> u32 {
    let a_chars: Vec<char> = a.chars().collect();
    let b_chars: Vec<char> = b.chars().collect();
    if a_chars.len() < 2 || b_chars.len() < 2 {
        return 0;
    }
    let mut b_used = vec![false; b_chars.len() - 1];
    let mut matches = 0usize;
    for window in a_chars.windows(2) {
        for index in 0..b_chars.len() - 1 {
            if !b_used[index] && b_chars[index] == window[0] && b_chars[index + 1] == window[1] {
                b_used[index] = true;
                matches += 1;
                break;
            }
        }
    }
    let total = (a_chars.len() - 1) + (b_chars.len() - 1);
    ((matches * 2 * 100) / total) as u32
}

/// Returns the best `(index, score)` above [MATCH_THRESHOLD].
pub fn best_match(query: &str, candidates: &[String]) -> Option<(usize, u32)> {
    let mut best: Option<(usize, u32)> = None;
    for (index, candidate) in candidates.iter().enumerate() {
        let score = score_titles(query, candidate);
        if best.map(|(_, best_score)| score > best_score).unwrap_or(true) {
            best = Some((index, score));
        }
    }
    best.filter(|(_, score)| *score >= MATCH_THRESHOLD)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identical_titles_score_perfectly() {
        assert_eq!(score_titles("One Piece", "One Piece"), 100);
        assert_eq!(score_titles("  ONE   piece ", "one piece"), 100);
    }

    #[test]
    fn season_suffix_still_matches() {
        let score = score_titles("Attack on Titan", "Attack on Titan Season 2");
        assert!(score >= MATCH_THRESHOLD, "score was {score}");
    }

    #[test]
    fn adjacent_titles_do_not_match() {
        let score = score_titles("One Piece", "Bleach");
        assert!(score < MATCH_THRESHOLD, "score was {score}");
    }

    #[test]
    fn best_match_picks_highest_score() {
        let candidates = vec![
            "Bleach".to_owned(),
            "One Piece".to_owned(),
            "One Punch Man".to_owned(),
        ];
        assert_eq!(best_match("One Piece", &candidates), Some((1, 100)));
    }

    #[test]
    fn best_match_returns_none_below_threshold() {
        let candidates = vec!["Bleach".to_owned(), "Naruto".to_owned()];
        assert_eq!(best_match("Frieren", &candidates), None);
    }

    #[test]
    fn normalization_drops_punctuation_and_years() {
        assert_eq!(
            normalize_for_match("Jujutsu Kaisen (2019)"),
            "jujutsu kaisen"
        );
        assert_eq!(normalize_for_match("Re:ZERO"), "re zero");
    }
}
