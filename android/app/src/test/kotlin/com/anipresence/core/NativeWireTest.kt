package com.anipresence.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeWireTest {
    @Test
    fun parsesMediaFields() {
        val parsed = NativeWire.parseMedia("Frieren\u001F12\u001F2")
        assertEquals(ParsedMedia("Frieren", 12, 2), parsed)
    }

    @Test
    fun parsesMediaWithUnknownEpisode() {
        val parsed = NativeWire.parseMedia("Pretender\u001F\u001F")
        assertEquals(ParsedMedia("Pretender", null, null), parsed)
    }

    @Test
    fun parsesMatchAndRejectsMisses() {
        assertEquals(TitleMatch(2, 87), NativeWire.parseMatch("2\u001F87"))
        assertNull(NativeWire.parseMatch("-1\u001F0"))
        assertNull(NativeWire.parseMatch("garbage"))
    }

    @Test
    fun parsesProgressDecision() {
        val decision = NativeWire.parseDecision("update\u001F7\u001Fwatching")
        assertEquals(ProgressDecision(true, 7, "watching"), decision)
        assertEquals(false, NativeWire.parseDecision("none\u001F5\u001Fcompleted").shouldUpdate)
    }

    @Test
    fun parsesPresenceAndDropsEmptyFields() {
        val presence = NativeWire.parsePresence("Frieren\u001FEpisode 5 of 28\u001FAniPresence\u001F1700000000")
        assertEquals("Frieren", presence.details)
        assertEquals("Episode 5 of 28", presence.state)
        assertEquals("AniPresence", presence.largeText)
        assertEquals(1_700_000_000L, presence.startTimestamp)
        assertNull(NativeWire.parsePresence("Title\u001F\u001F\u001F").state)
    }
}
