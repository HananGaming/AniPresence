package com.anipresence.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncQueueCodecTest {
    private val sample = PendingUpdate(
        provider = "anilist",
        animeId = 21,
        animeTitle = "One Piece",
        episode = 1080,
        status = "watching",
        createdAtMs = 1_700_000_000_000,
        attempts = 2,
        lastError = "network",
    )

    @Test
    fun roundTripsUpdates() {
        assertEquals(listOf(sample), SyncQueueCodec.decode(SyncQueueCodec.encode(listOf(sample))))
    }

    @Test
    fun emptyInputDecodesToEmptyList() {
        assertEquals(emptyList<PendingUpdate>(), SyncQueueCodec.decode(null))
        assertEquals(emptyList<PendingUpdate>(), SyncQueueCodec.decode(""))
        assertEquals(emptyList<PendingUpdate>(), SyncQueueCodec.decode("[]"))
    }

    @Test
    fun malformedJsonIsIgnored() {
        assertTrue(SyncQueueCodec.decode("{not json").isEmpty())
    }

    @Test
    fun invalidEntriesAreFiltered() {
        val encoded = SyncQueueCodec.encode(
            listOf(
                sample,
                sample.copy(animeId = 0),
                sample.copy(episode = 0),
                sample.copy(provider = ""),
            ),
        )
        assertEquals(listOf(sample), SyncQueueCodec.decode(encoded))
    }
}
