package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTest {
    @Test fun heightScaleChangesOnlyTheKeys() {
        val base = Metrics.portrait(2.625f)
        val tall = Metrics.portrait(2.625f, 1.16f)
        assertEquals(base.keyH * 1.16f, tall.keyH, 0.01f)
        assertEquals(base.barH, tall.barH, 0f)
        assertEquals(base.hGap, tall.hGap, 0f)
        assertTrue(tall.totalHeight > base.totalHeight)
    }

    @Test fun everyStepOfTheSettingIsDistinct() {
        val steps = com.markfoundry.keyboard.HEIGHT_SCALES.map { Metrics.portrait(2.625f, it).totalHeight }
        assertEquals(steps.sorted(), steps)
        assertEquals(steps.size, steps.toSet().size)
        assertEquals(com.markfoundry.keyboard.HEIGHT_NAMES.size, steps.size)
        assertEquals(1f, com.markfoundry.keyboard.HEIGHT_SCALES[com.markfoundry.keyboard.DEFAULT_HEIGHT], 0f)
    }

    /** Screen heights in dp: S24 upright and on its side, an unfolded Fold on its side, a tablet, a small phone on its side. */
    @Test fun heightNotOrientationPicksTheCompactKeys() {
        assertFalse(Metrics.compact(914))
        assertTrue(Metrics.compact(411))
        assertTrue(Metrics.compact(320))
        assertFalse(Metrics.compact(673)) // unfolded, wider than tall, yet room for full-size keys
        assertFalse(Metrics.compact(800))
        assertFalse(Metrics.compact(0)) // unknown: the full keys
    }

    @Test fun keyboardWidthIsCappedOnlyWhereThereIsRoom() {
        val d = 2.625f
        // Phones use their full width, upright and on their side.
        assertEquals(411 * d, Layouts.keyboardWidth(411 * d, d, compact = false), 0f)
        assertEquals(914 * d, Layouts.keyboardWidth(914 * d, d, compact = true), 0f)
        // A tablet or an unfolded phone gets keys of typing size, not a tenth of 1280 dp each.
        val tablet = Layouts.keyboardWidth(1280 * d, d, compact = false)
        assertEquals(Layouts.MAX_WIDTH_DP * d, tablet, 0f)
        assertTrue(tablet / d / 10 in 55f..70f)
        assertEquals(Layouts.MAX_WIDTH_DP * d, Layouts.keyboardWidth(841 * d, d, compact = false), 0f)
    }

    @Test fun aLabelTooWideForItsKeyShrinksToFit() {
        // One-handed on a 320 dp phone: "123" (about 28 dp at 16 dp) on a 26 dp key, less 6 dp of padding.
        val size = Layouts.fitTextSize(16f, 28f, 20f)
        assertEquals(16f * 20f / 28f, size, 0.001f)
        assertTrue(28f * size / 16f <= 20f + 0.001f)
        assertEquals(16f, Layouts.fitTextSize(16f, 18f, 20f), 0f)
        assertEquals(16f, Layouts.fitTextSize(16f, 18f, 0f), 0f)
    }
}
