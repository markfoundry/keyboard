package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.KeyA11y
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Page
import com.markfoundry.keyboard.ui.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyA11yTest {
    @Test fun keyIdsRoundTripAndNeverMeetTheBarIds() {
        val seen = HashSet<Int>()
        for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS, Page.EMOJI)) {
            val rows = Layouts.build(page, showEmoji = true, showGlobe = true, keys = KeySet(FieldKind.URL))
            for ((r, row) in rows.withIndex()) for (c in row.indices) {
                val id = KeyA11y.keyId(r, c)
                assertTrue(KeyA11y.isKey(id))
                assertFalse(KeyA11y.isSuggestion(id))
                assertEquals(r, KeyA11y.rowOf(id))
                assertEquals(c, KeyA11y.colOf(id))
                assertTrue(id > 0) // View.NO_ID is -1 and 0 is never used
                seen += id
            }
        }
        for (id in listOf(KeyA11y.SUGGESTION0, KeyA11y.SUGGESTION0 + 2, KeyA11y.BAR_RETURN, KeyA11y.STRIP_GLOBE, KeyA11y.SEARCH_PILL)) {
            assertFalse(KeyA11y.isKey(id))
            assertFalse(id in seen)
        }
        assertTrue(KeyA11y.isSuggestion(KeyA11y.SUGGESTION0 + 1))
        assertFalse(KeyA11y.isSuggestion(KeyA11y.BAR_RETURN))
    }

    @Test fun lettersAreSpokenWithTheShiftState() {
        assertEquals("a", KeyA11y.describe(KeyKind.CHAR, "a", Shift.OFF, "return"))
        assertEquals("capital A", KeyA11y.describe(KeyKind.CHAR, "a", Shift.ONCE, "return"))
        assertEquals("capital Q", KeyA11y.describe(KeyKind.CHAR, "q", Shift.LOCK, "return"))
        // Digits and symbols do not change with shift.
        assertEquals("1", KeyA11y.describe(KeyKind.CHAR, "1", Shift.ONCE, "return"))
        assertEquals("period", KeyA11y.describe(KeyKind.CHAR, ".", Shift.OFF, "return"))
        assertEquals("question mark", KeyA11y.describe(KeyKind.CHAR, "?", Shift.ONCE, "return"))
        assertEquals(".com", KeyA11y.describe(KeyKind.CHAR, ".com", Shift.OFF, "return"))
    }

    @Test fun specialKeysSayWhatTheyDo() {
        assertEquals("delete", KeyA11y.describe(KeyKind.DELETE, "", Shift.OFF, "return"))
        assertEquals("space", KeyA11y.describe(KeyKind.SPACE, "space", Shift.OFF, "return"))
        assertEquals("return", KeyA11y.describe(KeyKind.RETURN, "return", Shift.OFF, "return"))
        assertEquals("search", KeyA11y.describe(KeyKind.RETURN, "return", Shift.OFF, "search"))
        assertEquals("shift", KeyA11y.describe(KeyKind.SHIFT, "", Shift.OFF, "return"))
        assertEquals("shift, on", KeyA11y.describe(KeyKind.SHIFT, "", Shift.ONCE, "return"))
        assertEquals("caps lock, on", KeyA11y.describe(KeyKind.SHIFT, "", Shift.LOCK, "return"))
        assertEquals("numbers", KeyA11y.describe(KeyKind.MODE_NUM, "123", Shift.OFF, "return"))
        assertEquals("letters", KeyA11y.describe(KeyKind.MODE_ABC, "ABC", Shift.OFF, "return"))
        assertEquals("symbols", KeyA11y.describe(KeyKind.MODE_SYM, "#+=", Shift.OFF, "return"))
        assertEquals("emoji", KeyA11y.describe(KeyKind.EMOJI, "", Shift.OFF, "return"))
        assertEquals("next keyboard", KeyA11y.describe(KeyKind.GLOBE, "", Shift.OFF, "return"))
    }

    @Test fun everyKeyOnEveryPageHasWords() {
        for (keys in listOf(KeySet.TEXT, KeySet(FieldKind.EMAIL), KeySet(FieldKind.URL), KeySet(FieldKind.NUMBER), KeySet(FieldKind.PHONE)))
            for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS, Page.EMOJI))
                for (row in Layouts.build(page, showEmoji = true, showGlobe = true, keys = keys)) for (k in row) {
                    if (k.kind == KeyKind.SPACER) continue
                    assertTrue("${k.kind} ${k.label}", KeyA11y.describe(k.kind, k.label, Shift.OFF, "return").isNotBlank())
                }
        // The emoji tabs are spoken by their section names.
        val tabs = Layouts.build(Page.EMOJI, true, false)[3].filter { it.kind == KeyKind.TAB }
        assertEquals(Layouts.EMOJI_TABS, tabs.map { KeyA11y.describe(it.kind, it.label, Shift.OFF, "return") })
    }
}
