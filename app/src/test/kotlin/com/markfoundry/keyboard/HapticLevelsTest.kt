package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.HapticLevels
import com.markfoundry.keyboard.ui.Prim
import com.markfoundry.keyboard.ui.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticLevelsTest {
    private val levels = HapticLevels.NAMES.indices

    @Test fun everyStepHasANameAndTheDefaultIsInRange() {
        assertEquals(5, HapticLevels.NAMES.size)
        assertTrue(HapticLevels.DEFAULT in levels)
    }

    @Test fun everyPlanIsAValidStrength() {
        for (tap in Tap.values()) for (l in levels) {
            val p = HapticLevels.plan(l, tap)
            assertTrue("$tap $l", p.scale > 0f && p.scale <= 1f)
            assertTrue(HapticLevels.amplitude(p) in 1..255)
        }
    }

    /** A higher step is never weaker: the primitive may change (tick to click) but the strength must not drop within one primitive. */
    @Test fun aHigherStepNeverFeelsWeaker() {
        for (tap in Tap.values()) for (l in 1 until HapticLevels.NAMES.size) {
            val a = HapticLevels.plan(l - 1, tap)
            val b = HapticLevels.plan(l, tap)
            if (a.prim == b.prim) assertTrue("$tap $l", b.scale >= a.scale)
            else assertTrue("$tap $l: the primitive only steps up", rank(b.prim) >= rank(a.prim) || tap == Tap.DELETE)
        }
        // And the extremes are really different, so the slider does something.
        for (tap in listOf(Tap.LETTER, Tap.MODIFIER)) {
            assertTrue(HapticLevels.amplitude(HapticLevels.plan(0, tap)) < HapticLevels.amplitude(HapticLevels.plan(4, tap)))
        }
    }

    @Test fun outOfRangeStepsAreClamped() {
        assertEquals(HapticLevels.plan(0, Tap.LETTER).scale, HapticLevels.plan(-3, Tap.LETTER).scale, 0f)
        assertEquals(HapticLevels.plan(4, Tap.LETTER).scale, HapticLevels.plan(99, Tap.LETTER).scale, 0f)
    }

    @Test fun aHoldIsAtLeastAsFullAsATap() {
        for (l in levels) assertTrue(HapticLevels.plan(l, Tap.LONG).scale >= HapticLevels.plan(l, Tap.MODIFIER).scale)
    }

    private fun rank(p: Prim) = when (p) { Prim.LOW_TICK -> 0; Prim.TICK -> 1; Prim.CLICK -> 2 }
}
