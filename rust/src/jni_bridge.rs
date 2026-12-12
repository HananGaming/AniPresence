//! JNI boundary layer between the Android app and the core engine.
//!
//! Every function only translates JNI values, calls pure Rust logic from the
//! crate root and returns a string-encoded result. The wire formats are
//! documented in `docs/jni.md`. Compiled for Android targets only.
//!
//! Kotlin declarations live in `AniPresenceNative` (a Kotlin `object`), so the
//! second JNI argument is a `JObject` (the singleton), not a `JClass`.

use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jint, jlong};
use jni::EnvUnowned;

/// Field separator used by every string-encoded result.
const FIELD_SEPARATOR: char = '\u{1F}';

fn join_fields(fields: &[String]) -> String {
    fields.join(&FIELD_SEPARATOR.to_string())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeNormalizeTitle<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    input: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let input = input.try_to_string(env)?;
        JString::from_str(env, crate::normalize_title(&input))
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Encodes `ParsedMedia` as `title <US> episode <US> season` (empty = unknown).
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeParseMedia<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    title: JString<'caller>,
    artist: JString<'caller>,
    album: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let title = title.try_to_string(env)?;
        let artist = artist.try_to_string(env)?;
        let album = album.try_to_string(env)?;
        let parsed = crate::media::parse_media(
            optional(&artist),
            &title,
            optional(&album),
        );
        let encoded = join_fields(&[
            parsed.title,
            parsed.episode.map(|value| value.to_string()).unwrap_or_default(),
            parsed.season.map(|value| value.to_string()).unwrap_or_default(),
        ]);
        JString::from_str(env, &encoded)
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Encodes the best match as `index <US> score`, or `-1 <US> 0`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeMatchTitle<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    query: JString<'caller>,
    candidates: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let query = query.try_to_string(env)?;
        let candidates = candidates.try_to_string(env)?;
        let candidates: Vec<String> = candidates
            .split('\n')
            .map(|candidate| candidate.trim().to_owned())
            .filter(|candidate| !candidate.is_empty())
            .collect();
        let (index, score) = crate::matching::best_match(&query, &candidates)
            .map(|(index, score)| (index as i64, score))
            .unwrap_or((-1, 0));
        JString::from_str(env, &join_fields(&[index.to_string(), score.to_string()]))
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Encodes the sync decision as `action <US> episode <US> status`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeDecideProgress<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    progress: jint,
    total: jint,
    status: JString<'caller>,
    detected: jint,
    auto_complete: jboolean,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let status = status.try_to_string(env)?;
        let current = if progress >= 0 && progress <= i32::MAX as i32 {
            crate::sync::EntryStatus::parse(&status).map(|status| crate::sync::ProgressState {
                episode: progress as u32,
                total_episodes: (total > 0).then_some(total as u32),
                status,
            })
        } else {
            None
        };
        let decision = crate::sync::decide_progress(
            current,
            detected.max(0) as u32,
            auto_complete != 0,
        );
        let action = match decision.action {
            crate::sync::SyncAction::None => "none",
            crate::sync::SyncAction::Update => "update",
        };
        JString::from_str(
            env,
            &join_fields(&[
                action.to_owned(),
                decision.episode.to_string(),
                decision.status.as_str().to_owned(),
            ]),
        )
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Encodes an anime presence as `details <US> state <US> largeText <US> start`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeAnimePresence<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    title: JString<'caller>,
    episode: jint,
    total: jint,
    paused: jboolean,
    started_at: jlong,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let title = title.try_to_string(env)?;
        let presence = crate::presence::anime_presence(
            &title,
            (episode > 0).then_some(episode as u32),
            (total > 0).then_some(total as u32),
            paused != 0,
            (started_at > 0).then_some(started_at),
        );
        JString::from_str(env, &encode_presence(&presence))
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Encodes a music presence as `details <US> state <US> largeText <US> start`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeMusicPresence<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    track: JString<'caller>,
    artist: JString<'caller>,
    paused: jboolean,
    started_at: jlong,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let track = track.try_to_string(env)?;
        let artist = artist.try_to_string(env)?;
        let presence = crate::presence::music_presence(
            &track,
            optional(&artist),
            paused != 0,
            (started_at > 0).then_some(started_at),
        );
        JString::from_str(env, &encode_presence(&presence))
    });

    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

fn optional(value: &str) -> Option<&str> {
    let trimmed = value.trim();
    (!trimmed.is_empty()).then_some(trimmed)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeDiscordHandshake<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    client_id: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let client_id = client_id.try_to_string(env)?;
        JString::from_str(env, &crate::discord::handshake_payload(&client_id))
    });
    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeDiscordSetActivity<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    details: JString<'caller>,
    state: JString<'caller>,
    large_text: JString<'caller>,
    start_timestamp: jlong,
    pid: jint,
    nonce: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let activity = crate::discord::DiscordActivity {
            details: details.try_to_string(env)?,
            state: Some(state.try_to_string(env)?).filter(|value| !value.is_empty()),
            large_text: Some(large_text.try_to_string(env)?).filter(|value| !value.is_empty()),
            start_timestamp: (start_timestamp > 0).then_some(start_timestamp),
        };
        let nonce = nonce.try_to_string(env)?;
        JString::from_str(
            env,
            &crate::discord::set_activity_payload(&activity, pid.max(0) as u32, &nonce),
        )
    });
    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_anipresence_core_AniPresenceNative_nativeDiscordClearActivity<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    pid: jint,
    nonce: JString<'caller>,
) -> JString<'caller> {
    let outcome = unowned_env.with_env(|env| -> Result<_, jni::errors::Error> {
        let nonce = nonce.try_to_string(env)?;
        JString::from_str(
            env,
            &crate::discord::clear_activity_payload(pid.max(0) as u32, &nonce),
        )
    });
    outcome.resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

fn encode_presence(presence: &crate::presence::Presence) -> String {
    join_fields(&[
        presence.details.clone(),
        presence.state.clone().unwrap_or_default(),
        presence.large_text.clone().unwrap_or_default(),
        presence
            .start_timestamp
            .map(|value| value.to_string())
            .unwrap_or_default(),
    ])
}
