package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import com.markfoundry.keyboard.ui.Strip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The strip under the keys, with insets measured on a Galaxy S24 and on the API 35 emulator. */
class StripTest {
    @Test fun samsungGestureNavigationIsNotAButtonBar() {
        // Galaxy S24: a 39 px handle and 84 px of gestures, with the hide arrow in the bottom 90 px or so.
        for (d in listOf(2.625f, 2.8125f, 3f)) {
            assertFalse(Strip.buttonBar(tappableBottom = 0, density = d))
            assertFalse(Strip.buttonBar(39, d))
            assertFalse(Strip.buttonBar(84, d))
            assertFalse(Strip.buttonBar(90, d))
        }
    }

    @Test fun systemButtonsUnderTheKeyboardAreAButtonBar() {
        // Emulator, three buttons: nav 126, tappable 126. Gesture navigation there draws back and switcher buttons in
        // the keyboard's own window: nav 63 but tappable 126, and they covered the globe.
        assertTrue(Strip.buttonBar(tappableBottom = 126, density = 2.625f))
        // Three buttons on a 3x phone: 48 dp.
        assertTrue(Strip.buttonBar(144, 3f))
    }

    @Test fun theBottomIsTheLargerOfTheBarItsGestureZoneAndTheButtons() {
        assertEquals(Strip.Bottom(84, false), Strip.bottom(nav = 39, gesture = 84, tappable = 0, density = 2.8125f)) // Galaxy S24
        assertEquals(Strip.Bottom(126, true), Strip.bottom(nav = 63, gesture = 126, tappable = 126, density = 2.625f)) // emulator
        assertEquals(Strip.Bottom.NONE, Strip.bottom(0, 0, 0, 3f))
    }

    @Test fun aWindowReadingThatArrivedEmptyIsReplacedByTheDisplaysOwn() {        val display = Strip.Bottom(84, false)
        for (sdk in listOf(35, 36, 37)) {
            assertEquals("sdk $sdk", display, Strip.settle(Strip.Bottom.NONE, sdk) { display })
            assertEquals("the button bar of the display is kept", Strip.Bottom(126, true), Strip.settle(Strip.Bottom.NONE, sdk) { Strip.Bottom(126, true) })
            assertEquals("two empty readings stay empty", Strip.Bottom.NONE, Strip.settle(Strip.Bottom.NONE, sdk) { Strip.Bottom.NONE })
        }
    }

    /**
     * The display's reading describes a full-screen app, so on a tablet it includes the whole taskbar, which is tucked
     * away while a keyboard is up: taking it over the window's own would leave a blank band under the keys.
     */
    @Test fun aWindowReadingAboveZeroWinsEvenWhenTheDisplaysIsLarger() {
        val taskbar = Strip.Bottom(120, true)
        for (sdk in listOf(30, 34, 35, 36)) {
            assertEquals("sdk $sdk", Strip.Bottom(48, false), Strip.settle(Strip.Bottom(48, false), sdk) { taskbar })
            assertEquals("sdk $sdk", Strip.Bottom(39, false), Strip.settle(Strip.Bottom(39, false), sdk) { Strip.Bottom(84, false) })
            assertEquals("sdk $sdk", Strip.Bottom(126, true), Strip.settle(Strip.Bottom(126, true), sdk) { Strip.Bottom(84, false) })
        }
    }

    /** Before Android 15 the system lifts the keyboard above the bar itself: a window reading of 0 is right there. */
    @Test fun beforeAndroid15AnEmptyWindowReadingStaysEmpty() {
        for (sdk in listOf(30, 33, 34)) {
            assertEquals("sdk $sdk", Strip.Bottom.NONE, Strip.settle(Strip.Bottom.NONE, sdk) { Strip.Bottom(84, false) })
        }
    }

    @Test fun theDisplayIsOnlyAskedWhenItsReadingIsUsed() {
        var asked = 0
        val display = { asked++; Strip.Bottom(84, false) }
        Strip.settle(Strip.Bottom(39, false), 35, display)
        Strip.settle(Strip.Bottom.NONE, 34, display)
        assertEquals(0, asked)
        Strip.settle(Strip.Bottom.NONE, 35, display)
        assertEquals(1, asked)
    }

    @Test fun touchesBelowTheKeysAreHeldBackThenIgnored() {
        val d = 3f
        val m = Metrics.portrait(d)
        val slop = Strip.SLOP_DP * d
        assertEquals(Strip.Zone.KEYS, Strip.zone(m.totalHeight - 1f, m.totalHeight, slop))
        assertEquals(Strip.Zone.SLOP, Strip.zone(m.totalHeight, m.totalHeight, slop))
        assertEquals(Strip.Zone.SLOP, Strip.zone(m.totalHeight + slop - 1f, m.totalHeight, slop))
        assertEquals(Strip.Zone.OUTSIDE, Strip.zone(m.totalHeight + slop, m.totalHeight, slop))
        assertEquals(Strip.Zone.OUTSIDE, Strip.zone(m.totalHeight + 84f, m.totalHeight, slop))
    }

    /** A home swipe from the bottom-right corner of the number pad starts just under delete. */
    @Test fun theBottomRowStillOwnsItsOwnPaddingAndGaps() {
        val d = 3f
        val m = Metrics.portrait(d).pad()
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, keys = KeySet(FieldKind.NUMBER))
        val w = 1080f
        Layouts.place(rows, w, m)
        val delete = rows[3].last()
        assertEquals(KeyKind.DELETE, delete.kind)
        // In the bottom padding, under delete: still delete (the view only checks the zone below the keyboard).
        assertSame(delete, Layouts.hitKey(rows, m, w - 10f, m.totalHeight - 1f, pad = true))
        // The pad's empty corner is no key.
        assertNull(Layouts.hitKey(rows, m, rows[3][0].x + 5f, rows[3][0].y + 5f, pad = true))
        // On the letters a gap belongs to the nearest key.
        val letters = Layouts.build(Page.LETTERS, true, false)
        val lm = Metrics.portrait(d)
        Layouts.place(letters, w, lm)
        val q = letters[0][0]
        assertSame(q, Layouts.hitKey(letters, lm, 0f, q.y + q.h / 2f, pad = false))
        assertSame(letters[0][1], Layouts.hitKey(letters, lm, letters[0][1].x - lm.hGap / 4f, q.y + 1f, pad = false))
    }
}
