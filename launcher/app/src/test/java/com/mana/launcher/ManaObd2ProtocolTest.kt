package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaObd2ProtocolTest {
    @Test
    fun decodesStandardMode01Responses() {
        assertEquals(1726.0, ManaObd2Protocol.decode(
            ManaObd2Protocol.readOnlyPids.first { it.response == "0C" },
            "7E8 04 41 0C 1A F8"
        )!!, 0.001)
        assertEquals(100.0, ManaObd2Protocol.decode(
            ManaObd2Protocol.readOnlyPids.first { it.response == "0D" },
            "410D64>"
        )!!, 0.001)
        assertEquals(87.0, ManaObd2Protocol.decode(
            ManaObd2Protocol.readOnlyPids.first { it.response == "05" },
            "41 05 7F"
        )!!, 0.001)
        assertEquals(14.2, ManaObd2Protocol.decode(
            ManaObd2Protocol.readOnlyPids.first { it.response == "42" },
            "41 42 37 78"
        )!!, 0.001)
    }

    @Test
    fun unsupportedAndNegativeRepliesDoNotBecomeZero() {
        val rpm = ManaObd2Protocol.readOnlyPids.first { it.response == "0C" }
        assertNull(ManaObd2Protocol.decode(rpm, "NO DATA"))
        assertNull(ManaObd2Protocol.decode(rpm, "SEARCHING..."))
        assertNull(ManaObd2Protocol.decode(rpm, "?"))
    }

    @Test
    fun onlyReadOnlyInitializationAndMode01PidsAreWhitelisted() {
        ManaObd2Protocol.initializationCommands.forEach {
            assertTrue(ManaObd2Protocol.isAllowedCommand(it))
        }
        assertTrue(ManaObd2Protocol.isAllowedCommand("0100"))
        ManaObd2Protocol.readOnlyPids.forEach {
            assertTrue(ManaObd2Protocol.isAllowedCommand(it.command))
        }
        assertFalse(ManaObd2Protocol.isAllowedCommand("03"))
        assertFalse(ManaObd2Protocol.isAllowedCommand("04"))
        assertFalse(ManaObd2Protocol.isAllowedCommand("ATSH7DF"))
        assertFalse(ManaObd2Protocol.isAllowedCommand("010C;04"))
    }

    @Test
    fun formattingUsesReadableUnits() {
        val rpm = ManaObd2Protocol.readOnlyPids.first { it.response == "0C" }
        assertEquals("1726 об/мин", ManaObd2Protocol.format(1726.0, rpm))
    }
}
