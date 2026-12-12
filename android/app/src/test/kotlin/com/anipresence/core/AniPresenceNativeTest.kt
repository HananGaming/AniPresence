package com.anipresence.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * On a plain JVM unit test there is no Android shared library, so the bridge
 * must degrade gracefully instead of crashing with UnsatisfiedLinkError.
 */
class AniPresenceNativeTest {
    @Test
    fun nativeLibraryIsReportedUnavailableOnJvm() {
        assertFalse(AniPresenceNative.isAvailable)
        assertNull(AniPresenceNative.normalizeTitle("  Spy   x Family "))
    }
}
