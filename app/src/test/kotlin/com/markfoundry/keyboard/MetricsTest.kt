package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.Metrics
import org.junit.Assert.assertEquals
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
}
