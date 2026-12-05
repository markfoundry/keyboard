package com.markfoundry.keyboard.ui

/**
 * Shift held by one finger while others type. The first character typed during the hold makes it a chord: the caller
 * sends onShiftHold(true) before that character, and lifting shift then ends the chord with onShiftHold(false) instead
 * of acting as a tap. Every chord that starts is ended exactly once, by the lift, a cancel or [drop].
 */
class ShiftChord {
    /** A finger is on shift right now. */
    var held = false
        private set
    private var chorded = false

    fun shiftDown() {
        held = true
        chorded = false
    }

    /** A character is about to be typed. True when this starts a chord, so the caller must send onShiftHold(true) first. */
    fun charTyped(): Boolean {
        if (!held || chorded) return false
        chorded = true
        return true
    }

    /** The shift finger lifted ([cancel] when the system took the touch away): [TAP], [END] or [NONE]. */
    fun shiftUp(cancel: Boolean): Int {
        val was = chorded
        held = false
        chorded = false
        return when {
            was -> END
            cancel -> NONE
            else -> TAP
        }
    }

    /** Every finger is gone (rebuild, hidden window): true when a chord was running and must be ended. */
    fun drop(): Boolean {
        val was = chorded
        held = false
        chorded = false
        return was
    }

    companion object {
        /** A plain tap of shift: today's onShift(). */
        const val TAP = 0
        /** The end of a chord: onShiftHold(false), and no onShift(). */
        const val END = 1
        const val NONE = 2
    }
}
