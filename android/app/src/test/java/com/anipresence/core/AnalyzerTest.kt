package com.anipresence.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyzerTest {

    @Test
    fun episodeFallback_patterns() {
        assertEquals(
            EpisodeFixture("Spy x Family", 12),
            Analyzer.parseEpisodeFallback("Spy x Family S01E12")?.let { EpisodeFixture(it.series, it.episode) }
        )
        assertEquals(1093, Analyzer.parseEpisodeFallback("One Piece Episode 1093")?.episode)
        assertEquals("One Piece", Analyzer.parseEpisodeFallback("One Piece Episode 1093")?.series)
        assertEquals(47, Analyzer.parseEpisodeFallback("Jujutsu Kaisen - 47")?.episode)
        assertNull(Analyzer.parseEpisodeFallback("Midnight City"))
        assertNull(Analyzer.parseEpisodeFallback("1917"))
        assertNull(Analyzer.parseEpisodeFallback(""))
    }

    private data class EpisodeFixture(val series: String, val episode: Int)

    @Test
    fun classify_musicPackages() {
        val e = PlaybackEvent(
            packageName = "com.spotify.music",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            state = "playing",
        )
        assertEquals(MediaKind.MUSIC, Analyzer.fallbackClassify(e))
    }

    @Test
    fun classify_animeByEpisodeMetadata() {
        val e = PlaybackEvent(
            packageName = "com.example.player",
            displayTitle = "Spy x Family S01E12",
            durationMs = 24 * 60 * 1000,
            state = "playing",
        )
        assertEquals(MediaKind.ANIME, Analyzer.fallbackClassify(e))
    }

    @Test
    fun classify_dialerIgnored() {
        val e = PlaybackEvent(packageName = "com.google.android.dialer", title = "Mom")
        assertEquals(MediaKind.UNKNOWN, Analyzer.fallbackClassify(e))
    }

    @Test
    fun fallbackAnalyze_musicUsesListeningFields() {
        val e = PlaybackEvent(
            packageName = "com.spotify.music",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            state = "playing",
        )
        val a = Analyzer.fallbackAnalyze(e, -1, 0.0, false, "")
        assertEquals(MediaKind.MUSIC, a.kind)
        assertEquals("Midnight City", a.details)
        assertEquals("M83 — Hurry Up", a.state)
        assertFalse(a.shouldSync)
    }

    @Test
    fun fallbackAnalyze_animeSyncsOnlyNearEnd() {
        val early = PlaybackEvent(
            packageName = "com.crunchyroll.crunchyroid",
            displayTitle = "Spy x Family S01E12",
            durationMs = 1_440_000,
            positionMs = 100_000,
            state = "playing",
        )
        val aEarly = Analyzer.fallbackAnalyze(early, 11, 0.95, false, "Spy x Family")
        assertEquals(MediaKind.ANIME, aEarly.kind)
        assertFalse(aEarly.shouldSync)

        val late = early.copy(positionMs = 1_300_000)
        val aLate = Analyzer.fallbackAnalyze(late, 11, 0.95, false, "Spy x Family")
        assertTrue(aLate.shouldSync)
        assertEquals(12, aLate.syncProgress)
        assertEquals("Episode 12 · Crunchyroll", aLate.state)
    }

    @Test
    fun pausedPrefixAdded() {
        val e = PlaybackEvent(
            packageName = "com.spotify.music",
            title = "Song",
            artist = "Artist",
            state = "paused",
        )
        val a = Analyzer.fallbackAnalyze(e, -1, 0.0, false, "")
        assertTrue(a.state.startsWith("Paused"))
    }

    @Test
    fun syncRules() {
        assertTrue(Analyzer.shouldSync(11, 12, 0.8, 0.9, false))
        assertFalse(Analyzer.shouldSync(12, 12, 1.0, 0.9, false)) // no downgrade/repeat
        assertFalse(Analyzer.shouldSync(0, 1, 1.0, 0.5, false)) // low confidence
        assertTrue(Analyzer.shouldSync(0, 1, 1.0, 0.5, true)) // confirmed
        assertFalse(Analyzer.shouldSync(0, 1, Double.NaN, 0.9, false))
    }

    @Test
    fun normalizeAndTruncate() {
        assertEquals("re zero starting life", Analyzer.normalizeTitle("Re:Zero - Starting Life"))
        assertEquals(128, Analyzer.truncateDiscord("a".repeat(200)).length)
        assertEquals(0.5, Analyzer.fractionWatched(50, 100), 0.001)
        assertEquals(0.0, Analyzer.fractionWatched(10, 0), 0.001)
    }
}
