package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.ShiftChord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShiftChordTest {
    @Test fun aPlainTapIsATap() {
        val c = ShiftChord()
        c.shiftDown()
        assertEquals(ShiftChord.TAP, c.shiftUp(cancel = false))
        assertFalse(c.held)
    }

    @Test fun lettersTypedWhileShiftIsHeldStartOneChordAndLiftingEndsIt() {
        val c = ShiftChord()
        c.shiftDown()
        assertTrue(c.charTyped()) // hold(true) before the first letter
        assertFalse(c.charTyped()) // and only once
        assertFalse(c.charTyped())
        assertEquals(ShiftChord.END, c.shiftUp(cancel = false)) // hold(false), no onShift()
        assertFalse(c.charTyped()) // typing after the lift is ordinary
    }

    @Test fun lettersWithoutShiftHeldNeverStartAChord() {
        val c = ShiftChord()
        assertFalse(c.charTyped())
        c.shiftDown()
        c.shiftUp(cancel = false)
        assertFalse(c.charTyped())
    }

    @Test fun aCancelledShiftIsNoTapButStillEndsItsChord() {
        val c = ShiftChord()
        c.shiftDown()
        assertEquals(ShiftChord.NONE, c.shiftUp(cancel = true))
        c.shiftDown()
        c.charTyped()
        assertEquals(ShiftChord.END, c.shiftUp(cancel = true))
    }

    @Test fun droppingEveryFingerEndsARunningChordOnce() {
        val c = ShiftChord()
        c.shiftDown()
        assertFalse(c.drop()) // no chord yet: nothing to end
        c.shiftDown()
        c.charTyped()
        assertTrue(c.drop())
        assertFalse(c.drop())
        assertFalse(c.held)
    }

    /** Every hold(true) is answered by exactly one hold(false), whatever order the fingers do things in. */
    @Test fun everyStartHasExactlyOneEnd() {
        val events = listOf("down", "char", "up", "cancel", "drop")
        val random = java.util.Random(7)
        repeat(2000) {
            val c = ShiftChord()
            var open = 0
            repeat(12) {
                when (events[random.nextInt(events.size)]) {
                    "down" -> if (!c.held) c.shiftDown()
                    "char" -> if (c.charTyped()) open++
                    "up" -> if (c.held && c.shiftUp(false) == ShiftChord.END) open--
                    "cancel" -> if (c.held && c.shiftUp(true) == ShiftChord.END) open--
                    "drop" -> if (c.drop()) open--
                }
                assertTrue(open in 0..1)
            }
            if (c.drop()) open--
            assertEquals(0, open)
        }
    }
}
