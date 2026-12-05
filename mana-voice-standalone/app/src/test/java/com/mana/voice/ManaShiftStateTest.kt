package com.mana.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaShiftStateTest {
    @Test fun singleTapCapitalizesOnlyNextCharacter() {
        val state = ManaShiftState()
        state.tap(1000L)
        assertTrue(state.shifted)
        assertFalse(state.capsLocked)
        assertEquals("A", state.transform('a'))
        state.consumeCharacter()
        assertFalse(state.shifted)
        assertEquals("b", state.transform('b'))
    }

    @Test fun doubleTapLocksUppercaseAndNextTapUnlocks() {
        val state = ManaShiftState()
        state.tap(1000L)
        state.tap(1300L)
        assertTrue(state.shifted)
        assertTrue(state.capsLocked)
        state.consumeCharacter()
        assertTrue(state.capsLocked)
        assertEquals("Z", state.transform('z'))
        state.tap(1800L)
        assertFalse(state.shifted)
        assertFalse(state.capsLocked)
    }

    @Test fun tapsOutsideWindowDoNotLock() {
        val state = ManaShiftState()
        state.tap(1000L)
        state.tap(1501L)
        assertFalse(state.capsLocked)
        assertFalse(state.shifted)
    }

    @Test fun resetClearsBothModes() {
        val state = ManaShiftState()
        state.tap(1000L)
        state.tap(1200L)
        state.reset()
        assertFalse(state.shifted)
        assertFalse(state.capsLocked)
    }

    @Test fun doubleTapAtExactWindowBoundaryLocks() {
        val state = ManaShiftState(doubleTapWindowMs = 450L)
        state.tap(1000L)
        state.tap(1450L)
        assertTrue(state.capsLocked)
        assertEquals("Я", state.transform('я'))
    }

    @Test fun capsLockPersistsAcrossMultipleCharacters() {
        val state = ManaShiftState()
        state.tap(1000L)
        state.tap(1200L)
        listOf('m', 'a', 'n', 'a').forEach { ch ->
            assertEquals(ch.uppercaseChar().toString(), state.transform(ch))
            state.consumeCharacter()
            assertTrue(state.capsLocked)
        }
    }

    @Test fun secondTapAfterWindowCancelsOneShotShift() {
        val state = ManaShiftState()
        state.tap(1000L)
        state.tap(1451L)
        assertFalse(state.capsLocked)
        assertFalse(state.shifted)
        assertEquals("a", state.transform('a'))
    }
}
