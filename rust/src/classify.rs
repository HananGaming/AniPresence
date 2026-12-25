//! Media classification: is this session anime/video (sync + `Watching`),
//! music (generic `Listening` presence), generic video, or noise?
//!
//! Pure heuristics over package name + `MediaMetadata` hints. Package rules
//! win first; metadata heuristics cover unknown players and browsers.

use crate::episode::parse_episode;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MediaKind {
    /// Likely anime/episodic video — eligible for AniList/MAL matching.
    AnimeVideo,
    /// Music/podcast audio — generic presence only, never list-synced.
    MusicAudio,
    /// Video without episode structure.
    GenericVideo,
    /// Nothing useful (calls, empty sessions, ignored packages).
    Unknown,
}

impl MediaKind {
    pub fn as_str(&self) -> &'static str {
        match self {
            MediaKind::AnimeVideo => "anime",
            MediaKind::MusicAudio => "music",
            MediaKind::GenericVideo => "video",
            MediaKind::Unknown => "unknown",
        }
    }
}

#[derive(Debug, Clone, Default)]
pub struct MediaHints {
    pub package_name: String,
    pub title: String,
    pub display_title: String,
    pub artist: String,
    pub album: String,
    pub media_id: String,
    /// Duration in ms, or <= 0 when unknown.
    pub duration_ms: i64,
}

const MUSIC_PACKAGES: &[&str] = &[
    "com.spotify.music",
    "com.google.android.apps.youtube.music",
    "com.apple.android.music",
    "com.soundcloud.android",
    "deezer.android.app",
    "com.aspiro.tidal",
    "com.amazon.mp3",
    "com.pandora.android",
    "fm.last.android",
];

const VIDEO_PACKAGES: &[&str] = &[
    "com.crunchyroll.crunchyroid",
    "com.netflix.mediaclient",
    "com.hulu.plus",
    "com.disney.disneyplus",
    "com.google.android.youtube",
    "com.brave.browser",
    "com.android.chrome",
    "org.mozilla.firefox",
    "com.microsoft.emmx",
    "org.videolan.vlc",
    "is.xyz.mpv",
];

const IGNORED_PACKAGES: &[&str] = &[
    "com.google.android.dialer",
    "com.samsung.android.dialer",
    "com.android.dialer",
    "com.android.server.telecom",
    "com.discord",
];

/// Human-readable source-app label for presence text; `""` when unknown.
pub fn source_label(package_name: &str) -> &'static str {
    match package_name {
        "com.spotify.music" => "Spotify",
        "com.google.android.apps.youtube.music" => "YouTube Music",
        "com.apple.android.music" => "Apple Music",
        "com.google.android.youtube" => "YouTube",
        "com.crunchyroll.crunchyroid" => "Crunchyroll",
        "com.netflix.mediaclient" => "Netflix",
        "com.android.chrome" => "Chrome",
        "org.mozilla.firefox" => "Firefox",
        "com.brave.browser" => "Brave",
        "org.videolan.vlc" => "VLC",
        "com.soundcloud.android" => "SoundCloud",
        "deezer.android.app" => "Deezer",
        "com.aspiro.tidal" => "Tidal",
        "com.amazon.mp3" => "Amazon Music",
        _ => "",
    }
}

pub fn classify_media(hints: &MediaHints) -> MediaKind {
    let pkg = hints.package_name.as_str();
    if IGNORED_PACKAGES.contains(&pkg) {
        return MediaKind::Unknown;
    }
    if MUSIC_PACKAGES.contains(&pkg) {
        return MediaKind::MusicAudio;
    }
    if VIDEO_PACKAGES.contains(&pkg) {
        let episodic =
            parse_episode(&hints.display_title).is_some() || parse_episode(&hints.title).is_some();
        return if episodic {
            MediaKind::AnimeVideo
        } else {
            MediaKind::GenericVideo
        };
    }

    let media_id = hints.media_id.to_ascii_lowercase();
    if media_id.starts_with("spotify:track:") || media_id.contains(":track:") {
        return MediaKind::MusicAudio;
    }

    let has_artist = !hints.artist.trim().is_empty();
    let has_album = !hints.album.trim().is_empty();
    if has_artist && has_album {
        return MediaKind::MusicAudio;
    }

    if parse_episode(&hints.display_title).is_some() || parse_episode(&hints.title).is_some() {
        return MediaKind::AnimeVideo;
    }

    let has_title = !hints.title.trim().is_empty() || !hints.display_title.trim().is_empty();
    if has_title && hints.duration_ms > 0 && hints.duration_ms < 10 * 60 * 1000 && has_artist {
        return MediaKind::MusicAudio;
    }
    if has_title && hints.duration_ms >= 10 * 60 * 1000 {
        return MediaKind::GenericVideo;
    }
    if has_title && has_artist {
        return MediaKind::MusicAudio;
    }
    MediaKind::Unknown
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hints(pkg: &str) -> MediaHints {
        MediaHints {
            package_name: pkg.to_string(),
            ..Default::default()
        }
    }

    #[test]
    fn music_packages_are_music() {
        for pkg in ["com.spotify.music", "com.google.android.apps.youtube.music"] {
            let mut h = hints(pkg);
            h.title = "Midnight City".into();
            h.artist = "M83".into();
            assert_eq!(classify_media(&h), MediaKind::MusicAudio, "{pkg}");
        }
    }

    #[test]
    fn spotify_media_id_is_music() {
        let mut h = hints("com.example.player");
        h.title = "Song".into();
        h.media_id = "spotify:track:4uLU6hMCjMI75M1A2tKUQC".into();
        assert_eq!(classify_media(&h), MediaKind::MusicAudio);
    }

    #[test]
    fn artist_and_album_is_music() {
        let mut h = hints("com.example.player");
        h.title = "Song".into();
        h.artist = "Artist".into();
        h.album = "Album".into();
        assert_eq!(classify_media(&h), MediaKind::MusicAudio);
    }

    #[test]
    fn episodic_title_is_anime() {
        let mut h = hints("com.example.player");
        h.display_title = "Spy x Family S01E12".into();
        h.duration_ms = 24 * 60 * 1000;
        assert_eq!(classify_media(&h), MediaKind::AnimeVideo);
    }

    #[test]
    fn crunchyroll_without_episode_is_video() {
        let mut h = hints("com.crunchyroll.crunchyroid");
        h.title = "Some Movie".into();
        assert_eq!(classify_media(&h), MediaKind::GenericVideo);
    }

    #[test]
    fn dialer_is_ignored() {
        let mut h = hints("com.google.android.dialer");
        h.title = "Mom".into();
        assert_eq!(classify_media(&h), MediaKind::Unknown);
    }

    #[test]
    fn empty_session_is_unknown() {
        assert_eq!(
            classify_media(&hints("com.example.player")),
            MediaKind::Unknown
        );
    }
}
