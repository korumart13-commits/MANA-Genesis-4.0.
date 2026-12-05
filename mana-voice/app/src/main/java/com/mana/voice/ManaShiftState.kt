package com.mana.voice

/** Gboard-like one-shot Shift and double-tap Caps Lock state. */
internal class ManaShiftState(private val doubleTapWindowMs: Long = 450L) {
    var shifted: Boolean = false
        private set
    var capsLocked: Boolean = false
        private set
    private var lastShiftTapAt: Long = 0L

    fun tap(nowMs: Long) {
        when {
            capsLocked -> {
                capsLocked = false
                shifted = false
                lastShiftTapAt = 0L
            }
            shifted && lastShiftTapAt != 0L &&
                nowMs >= lastShiftTapAt && nowMs - lastShiftTapAt <= doubleTapWindowMs -> {
                capsLocked = true
                shifted = true
                lastShiftTapAt = 0L
            }
            else -> {
                shifted = !shifted
                lastShiftTapAt = if (shifted) nowMs.coerceAtLeast(1L) else 0L
            }
        }
    }

    /** Consume one-shot Shift after a character; Caps Lock remains active. */
    fun consumeCharacter() {
        if (!capsLocked) {
            shifted = false
            lastShiftTapAt = 0L
        }
    }

    fun reset() {
        shifted = false
        capsLocked = false
        lastShiftTapAt = 0L
    }

    fun transform(ch: Char): String = if (shifted) ch.uppercaseChar().toString() else ch.toString()
}
