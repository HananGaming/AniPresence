//! Presence text rendering: `{variable}` substitution + Discord limits.
//!
//! Discord `details`/`state` must be 2–128 characters; we truncate
//! char-safely (never split a UTF-8 sequence or a grapheme byte boundary).

/// Truncate to at most `max_chars` characters (char-boundary safe).
pub fn truncate_chars(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        return s.to_string();
    }
    let mut out: String = s.chars().take(max_chars).collect();
    out = out.trim_end().to_string();
    out
}

/// Replace `{key}` placeholders with values, then truncate to Discord's limit.
pub fn render_template(template: &str, vars: &[(&str, &str)]) -> String {
    let mut out = template.to_string();
    for (key, value) in vars {
        let pat = format!("{{{key}}}");
        out = out.replace(&pat, value);
    }
    truncate_chars(&out, 128)
}

/// Join non-empty parts with `sep`, skipping empties.
pub fn join_non_empty(parts: &[&str], sep: &str) -> String {
    parts
        .iter()
        .map(|p| p.trim())
        .filter(|p| !p.is_empty())
        .collect::<Vec<_>>()
        .join(sep)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn substitutes_variables() {
        let out = render_template(
            "{title} — Ep {episode}",
            &[("title", "Spy x Family"), ("episode", "12")],
        );
        assert_eq!(out, "Spy x Family — Ep 12");
    }

    #[test]
    fn unknown_placeholders_are_left_alone() {
        let out = render_template("{title} {missing}", &[("title", "X")]);
        assert_eq!(out, "X {missing}");
    }

    #[test]
    fn truncates_at_discord_limit() {
        let long = "a".repeat(200);
        let out = truncate_chars(&long, 128);
        assert_eq!(out.chars().count(), 128);
    }

    #[test]
    fn truncation_is_char_safe() {
        let s = "é".repeat(200);
        let out = truncate_chars(&s, 128);
        assert_eq!(out.chars().count(), 128);
    }

    #[test]
    fn joins_skipping_empties() {
        assert_eq!(join_non_empty(&["A", "", "  ", "B"], " — "), "A — B");
        assert_eq!(join_non_empty(&["", ""], " — "), "");
    }
}
