package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.Trackpad
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackpadTest {
    private val d = 3f
    private val stepX = 9 * d
    private val stepY = 24 * d

    /** Feeds a straight drag in [n] equal moves and returns the total characters and lines moved. */
    private fun drag(pad: Trackpad, dx: Float, dy: Float, n: Int = 40): Pair<Int, Int> {
        var steps = 0
        var lines = 0
        repeat(n) {
            pad.move(dx / n, dy / n)
            steps += pad.steps
            lines += pad.lines
        }
        return steps to lines
    }

    @Test fun sidewaysMovesCharactersOnly() {
        assertEquals(10 to 0, drag(Trackpad(stepX, stepY), 90 * d + 1f, 0f))
        assertEquals(-10 to 0, drag(Trackpad(stepX, stepY), -(90 * d + 1f), 0f))
    }

    @Test fun upAndDownMoveLinesWithMoreTravelThanCharacters() {
        assertEquals(0 to 3, drag(Trackpad(stepX, stepY), 0f, 72 * d + 1f))
        assertEquals(0 to -2, drag(Trackpad(stepX, stepY), 0f, -(48 * d + 1f)))
        // The same travel sideways is many more characters.
        assertEquals(8 to 0, drag(Trackpad(stepX, stepY), 72 * d + 1f, 0f))
    }

    @Test fun aLongSweepWithSomeDriftStaysOnItsLine() {
        // 300 dp across while the thumb sinks 40 dp: well over one line of drift in total.
        val (steps, lines) = drag(Trackpad(stepX, stepY), 300 * d, 40 * d, n = 120)
        assertEquals(33, steps)
        assertEquals(0, lines)
    }

    @Test fun aVerticalDragWithSomeDriftKeepsItsColumn() {
        val (steps, lines) = drag(Trackpad(stepX, stepY), 15 * d, 120 * d, n = 60)
        assertEquals(0, steps)
        assertEquals(5, lines)
    }

    @Test fun oneBigJumpMovesSeveralAtOnceAndResetForgets() {
        val pad = Trackpad(stepX, stepY)
        pad.move(20 * d, 50 * d)
        assertEquals(2, pad.steps)
        assertEquals(2, pad.lines)
        pad.move(5 * d, 0f) // 2 dp left over plus 5: not yet a character
        assertEquals(0, pad.steps)
        pad.reset()
        assertEquals(0, pad.steps)
        pad.move(8 * d, 0f)
        assertEquals(0, pad.steps)
    }
}
