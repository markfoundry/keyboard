package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.SwatchLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwatchLayoutTest {
    @Test fun looksShareTheRowAndWrapWhenTheyDoNotFit() {
        assertEquals(2, SwatchLayout.columns(288f, 4, 140f, 8f))
        assertEquals(4, SwatchLayout.columns(700f, 4, 140f, 8f))
        assertEquals(1, SwatchLayout.columns(100f, 4, 140f, 8f)) // never zero columns, however narrow
        assertEquals(1, SwatchLayout.columns(300f, 0, 140f, 8f))
    }

    @Test fun rowsAreEvenSoSixAccentsNeverWrapFiveAndOne() {
        assertEquals(6, SwatchLayout.columns(339f, 6, 48f, 2f))
        assertEquals(3, SwatchLayout.columns(250f, 6, 48f, 2f))
        assertEquals(2, SwatchLayout.rows(6, SwatchLayout.columns(180f, 6, 48f, 2f)))
    }

    @Test fun tilesStayInsideTheWidthWithTheGapBetweenAndNeverShrinkBelowTheMinimum() {
        for (width in listOf(150f, 200f, 288f, 411f, 800f)) for (count in listOf(4, 6)) {
            val cols = SwatchLayout.columns(width, count, 48f, 2f)
            val tile = SwatchLayout.tileWidth(width, cols, 2f)
            for (i in 0 until count) {
                val left = SwatchLayout.left(i, cols, tile, 2f)
                assertTrue("$width/$count/$i", left >= 0f && left + tile <= width + 0.01f)
                if (i % cols > 0) assertEquals(2f, left - SwatchLayout.left(i - 1, cols, tile, 2f) - tile, 0.01f)
            }
            if (width >= 48f) assertTrue("$width/$count", tile >= 48f - 0.01f || cols == 1)
        }
    }
}
