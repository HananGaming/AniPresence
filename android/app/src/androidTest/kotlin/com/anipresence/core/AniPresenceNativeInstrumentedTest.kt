package com.anipresence.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the actual packaged Rust library on a device or emulator. */
@RunWith(AndroidJUnit4::class)
class AniPresenceNativeInstrumentedTest {
    @Before
    fun verifyNativeLibraryIsPackaged() {
        assertTrue(
            "libanipresence_core.so must be packaged for this device ABI",
            AniPresenceNative.isAvailable,
        )
    }

    @Test
    fun normalizeTitleHandlesOrdinaryInputAndWhitespace() = runBlocking {
        val result = RustTitleNormalizer().normalizeTitle("  Spy   x Family ")

        assertEquals(NativeNormalizationResult.Success("spy x family"), result)
    }

    @Test
    fun normalizeTitleCollapsesUnicodeWhitespace() = runBlocking {
        val result = RustTitleNormalizer().normalizeTitle("\t One\n Piece\u2003")

        assertEquals(NativeNormalizationResult.Success("one piece"), result)
    }

    @Test
    fun normalizeTitlePreservesUnicodeAndLowercasesLatinText() = runBlocking {
        val result = RustTitleNormalizer().normalizeTitle("  呪術廻戦   ÉPISODE ")

        assertEquals(NativeNormalizationResult.Success("呪術廻戦 épisode"), result)
    }

    @Test
    fun normalizeTitleHandlesEmptyInput() = runBlocking {
        val result = RustTitleNormalizer().normalizeTitle("")

        assertEquals(NativeNormalizationResult.Success(""), result)
    }

    @Test
    fun normalizeTitleHandlesWhitespaceOnlyInput() = runBlocking {
        val result = RustTitleNormalizer().normalizeTitle(" \t\n ")

        assertEquals(NativeNormalizationResult.Success(""), result)
    }
}
