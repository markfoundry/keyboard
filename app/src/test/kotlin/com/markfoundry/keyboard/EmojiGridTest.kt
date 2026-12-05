package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.EmojiGrid
import com.markfoundry.keyboard.ui.Metrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiGridTest {
    private val d = 2.625f

    private fun rows(m: Metrics) = EmojiGrid.rowsFor(m.emojiBottom(d) - m.emojiTop(d), d)

    @Test fun uprightTheGridIsFiveRowsOfAbout30dp() {
        val m = Metrics.portrait(d)
        assertEquals(5, rows(m))
        val cell = (m.emojiBottom(d) - m.emojiTop(d)) / 5 / d
        assertTrue("cell $cell dp", cell in 27f..33f)
        // About a dozen whole columns across a 411 dp phone, each a little wider than tall.
        val cols = EmojiGrid.columnsFor(411 * d, cell * d)
        assertTrue("cols $cols", cols in 11..13)
        assertTrue(411f / cols > cell)
    }

    @Test fun everyHeightSettingAndLandscapeKeepCellsUsable() {
        for (scale in HEIGHT_SCALES) {
            val m = Metrics.portrait(d, scale)
            val n = rows(m)
            assertTrue(n in 4..5)
            assertTrue((m.emojiBottom(d) - m.emojiTop(d)) / n / d >= 25f)
        }
        val land = Metrics.landscape(d)
        val n = rows(land)
        assertTrue(n in 3..4)
        assertTrue((land.emojiBottom(d) - land.emojiTop(d)) / n / d >= 25f)
    }

    @Test fun rowsAndColumnsStayInRange() {
        assertEquals(3, EmojiGrid.rowsFor(10f, d))
        assertEquals(5, EmojiGrid.rowsFor(1000 * d, d))
        assertEquals(6, EmojiGrid.columnsFor(0f, 30 * d))
    }
}
