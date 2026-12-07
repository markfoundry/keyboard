package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Page
import com.markfoundry.keyboard.ui.PageReturn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageReturnTest {
    @Test fun aMarkThenSpaceBringsTheLettersBack() {
        val r = PageReturn()
        r.typed(",")
        assertTrue(r.space())
    }

    @Test fun theLettersComeBackOnlyOnce() {
        val r = PageReturn()
        r.typed("?")
        assertTrue(r.space())
        assertFalse(r.space())
    }

    @Test fun spaceWithNothingTypedStaysOnThePage() {
        assertFalse(PageReturn().space())
    }

    @Test fun digitsWithSpacesStayOnThePage() {
        val r = PageReturn()
        r.typed("5")
        assertFalse(r.space())
        r.typed("1")
        r.typed("0")
        assertFalse(r.space())
    }

    @Test fun aDigitAfterTheMarkCancelsIt() {
        val r = PageReturn()
        r.typed(",")
        r.typed("4")
        assertFalse(r.space())
    }

    @Test fun anotherKeyBetweenCancelsIt() {
        val r = PageReturn()
        r.typed(".")
        r.reset() // delete, shift, a page key
        assertFalse(r.space())
    }

    @Test fun marksInsideWhatIsBeingTypedDoNotCount() {
        for (s in listOf("-", "/", "@", "(", "$", "&", "#", "+", "=", "€", "_")) {
            val r = PageReturn()
            r.typed(s)
            assertFalse("$s then space", r.space())
        }
    }

    @Test fun aLongPressStringIsNotAMark() {
        val r = PageReturn()
        r.typed("..")
        assertFalse(r.space())
        r.typed("")
        assertFalse(r.space())
    }

    /** The punctuation row of both pages is what the rule is for; a key added there must not slip past it. */
    @Test fun everyKeyOfThePunctuationRowArms() {
        for (page in listOf(Page.NUMBERS, Page.SYMBOLS)) {
            val row = Layouts.build(page, showEmoji = true, showGlobe = false)[2]
            val marks = row.filter { it.kind == KeyKind.CHAR }.map { it.label }
            assertEquals(listOf(".", ",", "?", "!", "'"), marks)
            for (m in marks) {
                val r = PageReturn()
                r.typed(m)
                assertTrue("$m on page $page", r.space())
            }
        }
    }
}
