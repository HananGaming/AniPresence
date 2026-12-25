//! Thin JNI boundary (see `docs/jni.md`): JSON in, JSON out, no panics
//! across the boundary, no business logic beyond calling the core modules.
//!
//! Kotlin: `com.anipresence.core.NativeCore.analyze(json: String): String`
//! Input fields: packageName, title, displayTitle, artist, album, mediaId,
//! durationMs, positionMs, playbackState, currentProviderProgress (-1 =
//! unknown), matchConfidence (0..1), userConfirmed (bool), matchTitle.
//! Output fields: kind, series, episode (null if none), details, state,
//! shouldSync, syncProgress (null if none).

use jni::JNIEnv;
use jni::objects::{JObject, JString};
use jni::sys::jstring;

use crate::classify::{classify_media, source_label, MediaHints};
use crate::decision::{fraction_watched, should_sync};
use crate::episode::parse_episode;
use crate::template::{join_non_empty, truncate_chars};

fn get_str<'a>(v: &'a serde_json::Value, key: &str) -> &'a str {
    v.get(key).and_then(|x| x.as_str()).unwrap_or("")
}
fn get_i64(v: &serde_json::Value, key: &str) -> i64 {
    v.get(key).and_then(|x| x.as_i64()).unwrap_or(0)
}
fn get_f64(v: &serde_json::Value, key: &str) -> f64 {
    v.get(key).and_then(|x| x.as_f64()).unwrap_or(0.0)
}
fn get_bool(v: &serde_json::Value, key: &str) -> bool {
    v.get(key).and_then(|x| x.as_bool()).unwrap_or(false)
}

fn analyze_impl(input: &str) -> String {
    let v: serde_json::Value = serde_json::from_str(input).unwrap_or(serde_json::Value::Null);
    let hints = MediaHints {
        package_name: get_str(&v, "packageName").to_string(),
        title: get_str(&v, "title").to_string(),
        display_title: get_str(&v, "displayTitle").to_string(),
        artist: get_str(&v, "artist").to_string(),
        album: get_str(&v, "album").to_string(),
        media_id: get_str(&v, "mediaId").to_string(),
        duration_ms: get_i64(&v, "durationMs"),
    };
    let kind = classify_media(&hints);
    let source = source_label(&hints.package_name);
    let parsed = parse_episode(&hints.display_title).or_else(|| parse_episode(&hints.title));
    let match_title = get_str(&v, "matchTitle");
    let series = if !match_title.trim().is_empty() {
        match_title.trim().to_string()
    } else if let Some(p) = &parsed {
        p.series.clone()
    } else if !hints.display_title.trim().is_empty() {
        hints.display_title.trim().to_string()
    } else {
        hints.title.trim().to_string()
    };
    let episode = parsed.as_ref().map(|p| p.episode);

    let paused = get_str(&v, "playbackState").eq_ignore_ascii_case("paused");
    let (details_raw, state_raw) = match kind {
        crate::classify::MediaKind::AnimeVideo => {
            let ep_text = match episode {
                Some(ep) => format!("Episode {ep}"),
                None => String::new(),
            };
            (
                series.clone(),
                join_non_empty(&[&ep_text, source], " · "),
            )
        }
        crate::classify::MediaKind::MusicAudio => (
            hints.title.clone(),
            join_non_empty(&[&hints.artist, &hints.album], " — "),
        ),
        crate::classify::MediaKind::GenericVideo => (
            if !hints.display_title.trim().is_empty() {
                hints.display_title.clone()
            } else {
                hints.title.clone()
            },
            source.to_string(),
        ),
        crate::classify::MediaKind::Unknown => (hints.title.clone(), source.to_string()),
    };
    let mut state = truncate_chars(&state_raw, 128);
    if paused {
        state = if state.is_empty() {
            "Paused".to_string()
        } else {
            truncate_chars(&format!("Paused · {state}"), 128)
        };
    }
    let details = truncate_chars(&details_raw, 128);

    let current_progress = get_i64(&v, "currentProviderProgress");
    let current_u32 = if current_progress < 0 {
        0
    } else {
        current_progress as u32
    };
    let fraction = fraction_watched(get_i64(&v, "positionMs"), hints.duration_ms);
    let do_sync = kind == crate::classify::MediaKind::AnimeVideo
        && episode.is_some_and(|ep| {
            should_sync(
                current_u32,
                ep,
                fraction,
                get_f64(&v, "matchConfidence"),
                get_bool(&v, "userConfirmed"),
            )
        });

    serde_json::json!({
        "kind": kind.as_str(),
        "series": series,
        "episode": episode,
        "details": details,
        "state": state,
        "shouldSync": do_sync,
        "syncProgress": if do_sync { episode } else { None },
    })
    .to_string()
}

#[no_mangle]
pub extern "system" fn Java_com_anipresence_core_NativeCore_analyze(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let input: String = env.get_string(&input).map(Into::into).unwrap_or_default();
        analyze_impl(&input)
    }));
    match result {
        Ok(value) => env
            .new_string(value)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => {
            let _ = env.throw_new("java/lang/RuntimeException", "panic in analyze");
            std::ptr::null_mut()
        }
    }
}
