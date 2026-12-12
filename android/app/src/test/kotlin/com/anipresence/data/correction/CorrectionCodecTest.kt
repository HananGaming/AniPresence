package com.anipresence.data.correction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionCodecTest {
    private val sample = TitleCorrection(
        packageName = "com.example.player",
        rawTitle = "Frieren - 12 [1080p]",
        correctedTitle = "Sousou no Frieren",
        episode = 12,
        updatedAtMs = 1_700_000_000_000,
    )

    @Test
    fun roundTripsCorrections() {
        assertEquals(
            listOf(sample),
            CorrectionCodec.decode(CorrectionCodec.encode(listOf(sample))),
        )
    }

    @Test
    fun malformedInputIsIgnored() {
        assertTrue(CorrectionCodec.decode(null).isEmpty())
        assertTrue(CorrectionCodec.decode("{broken").isEmpty())
    }

    @Test
    fun invalidEntriesAreFiltered() {
        val encoded = CorrectionCodec.encode(
            listOf(
                sample,
                sample.copy(packageName = ""),
                sample.copy(correctedTitle = " "),
            ),
        )
        assertEquals(listOf(sample), CorrectionCodec.decode(encoded))
    }
}
