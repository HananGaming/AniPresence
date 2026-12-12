package com.anipresence.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Test

class TitleNormalizerTest {
    @Test
    fun nativeCallRunsOnInjectedWorkerDispatcher() = runBlocking {
        val callerThread = Thread.currentThread()
        var nativeThread: Thread? = null
        val bridge = object : NativeTitleBridge {
            override val isAvailable = true

            override fun normalizeTitle(input: String): String {
                nativeThread = Thread.currentThread()
                return input.trim().lowercase()
            }
        }

        val result = RustTitleNormalizer(
            bridge = bridge,
            dispatcher = Dispatchers.Default,
        ).normalizeTitle("  Spy x Family ")

        assertEquals(NativeNormalizationResult.Success("spy x family"), result)
        assertNotSame(callerThread, nativeThread)
    }

    @Test
    fun unavailableLibraryDoesNotInvokeNativeMethod() = runBlocking {
        var invoked = false
        val bridge = object : NativeTitleBridge {
            override val isAvailable = false

            override fun normalizeTitle(input: String): String? {
                invoked = true
                return null
            }
        }

        val result = RustTitleNormalizer(bridge).normalizeTitle("One Piece")

        assertEquals(NativeNormalizationResult.Unavailable, result)
        assertFalse(invoked)
    }

    @Test
    fun nativeFailureIsMappedToError() = runBlocking {
        val bridge = object : NativeTitleBridge {
            override val isAvailable = true

            override fun normalizeTitle(input: String): String? {
                throw UnsatisfiedLinkError("missing test symbol")
            }
        }

        val result = RustTitleNormalizer(bridge).normalizeTitle("One Piece")

        assertEquals(NativeNormalizationResult.Error, result)
    }
}
