package com.anipresence.detection

import com.anipresence.core.PlaybackEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackRepositoryTest {

    @After
    fun tearDown() {
        PlaybackRepository.clear()
    }

    private fun event(
        pkg: String,
        title: String,
        state: String,
        updatedAtMs: Long = 0,
        source: String = "media_session",
    ) = PlaybackEvent(
        packageName = pkg,
        title = title,
        state = state,
        updatedAtMs = updatedAtMs,
        source = source,
    )

    @Test
    fun `multiple sessions coexist and playing sorts first`() {
        PlaybackRepository.publish(event("com.crunchyroll", "Episode 3", "paused", 200))
        PlaybackRepository.publish(event("com.spotify.music", "Song", "playing", 100))

        val active = PlaybackRepository.activeEvents()
        assertEquals(2, active.size)
        assertEquals("com.spotify.music", active[0].packageName)
        assertEquals("com.spotify.music", PlaybackRepository.current?.packageName)
    }

    @Test
    fun `republishing same package+source replaces its slot`() {
        PlaybackRepository.publish(event("com.crunchyroll", "Episode 3", "playing", 1))
        PlaybackRepository.publish(event("com.crunchyroll", "Episode 4", "playing", 2))

        val active = PlaybackRepository.activeEvents()
        assertEquals(1, active.size)
        assertEquals("Episode 4", active[0].title)
    }

    @Test
    fun `removing one session keeps the others`() {
        PlaybackRepository.publish(event("com.crunchyroll", "Episode 3", "paused", 1))
        PlaybackRepository.publish(event("com.spotify.music", "Song", "playing", 2))
        PlaybackRepository.removeForPackage("com.spotify.music", "media_session")

        val active = PlaybackRepository.activeEvents()
        assertEquals(1, active.size)
        assertEquals("com.crunchyroll", active[0].packageName)
        assertEquals("com.crunchyroll", PlaybackRepository.current?.packageName)
    }

    @Test
    fun `clear empties everything`() {
        PlaybackRepository.publish(event("com.spotify.music", "Song", "playing", 1))
        PlaybackRepository.clear()

        assertEquals(0, PlaybackRepository.activeEvents().size)
        assertNull(PlaybackRepository.current)
    }
}
