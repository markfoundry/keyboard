package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.Key
import com.markfoundry.keyboard.ui.Hand
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutsTest {
    private val email = KeySet(FieldKind.EMAIL)
    private val url = KeySet(FieldKind.URL)

    private fun names(row: List<Key>) = row.map { if (it.kind == KeyKind.CHAR) it.label else it.kind.name }

    private fun assertRowsFill(rows: List<List<Key>>) {
        for (row in rows) if (row.isNotEmpty()) assertEquals(10f, row.sumOf { it.weight.toDouble() }.toFloat(), 0.001f)
    }

    @Test fun plainTextKeepsItsBottomRow() {
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false)
        assertEquals(listOf("MODE_NUM", "EMOJI", "SPACE", "RETURN"), names(rows[3]))
        assertEquals(rows.map(::names), Layouts.build(Page.LETTERS, true, false, KeySet.TEXT).map(::names))
    }

    @Test fun emailGetsAtAndFullStopBesideANarrowerSpaceBar() {
        for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS)) {
            val rows = Layouts.build(page, showEmoji = true, showGlobe = false, keys = email)
            assertEquals(listOf("EMOJI", "SPACE", "@", ".", "RETURN"), names(rows[3]).drop(1))
            assertRowsFill(rows)
        }
        val plainSpace = Layouts.build(Page.LETTERS, true, false)[3].first { it.kind == KeyKind.SPACE }.weight
        val emailSpace = Layouts.build(Page.LETTERS, true, false, email)[3].first { it.kind == KeyKind.SPACE }.weight
        assertTrue(emailSpace < plainSpace)
    }

    @Test fun urlKeepsAFullSpaceBarAndOneDotKey() {
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, keys = url)
        assertEquals(listOf("MODE_NUM", "EMOJI", "SPACE", ".", "RETURN"), names(rows[3]))
        assertRowsFill(rows)
        val withGlobe = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = true, keys = url)
        assertRowsFill(withGlobe)
        for (r in listOf(rows, withGlobe)) assertTrue(r[3].first { it.kind == KeyKind.SPACE }.weight >= 2f)
        // The slash left the main row: it is still on the numbers page.
        assertTrue(Layouts.build(Page.NUMBERS, true, false, url)[1].any { it.label == "/" })
    }

    private fun pad(keys: KeySet) = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = true, keys = keys)

    @Test fun numberPadIsThreeByFourWithTheCornerTheFieldAllows() {
        val plain = pad(KeySet(FieldKind.NUMBER))
        assertEquals(listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("SPACER", "0", "DELETE")), plain.map(::names))
        assertEquals(listOf(".", "0", "DELETE"), names(pad(KeySet(FieldKind.NUMBER, decimal = true))[3]))
        assertEquals(listOf("-", "0", "DELETE"), names(pad(KeySet(FieldKind.NUMBER, signed = true))[3]))
        assertEquals(listOf("-", ".", "0", "DELETE"), names(pad(KeySet(FieldKind.NUMBER, decimal = true, signed = true))[3]))
        for (keys in listOf(KeySet(FieldKind.NUMBER), KeySet(FieldKind.NUMBER, decimal = true, signed = true))) assertRowsFill(pad(keys))
    }

    @Test fun phonePadHasLettersUnderDigitsAndHoldZeroForPlus() {
        val rows = pad(KeySet(FieldKind.PHONE))
        assertRowsFill(rows)
        assertEquals(listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"), rows.take(3).flatten().map { it.hint })
        assertEquals(listOf("*", "#", "0", "DELETE"), names(rows[3]))
        val zero = rows[3].first { it.label == "0" }
        assertEquals(listOf("+"), zero.alts)
        assertTrue(zero.altsOnly)
    }

    @Test fun padsKeepTheKeyboardHeight() {
        val m = Metrics.portrait(2.625f)
        assertEquals(m.totalHeight, m.pad().totalHeight, 0.01f)
        assertTrue(m.pad().keyH > m.keyH)
    }

    @Test fun heldEmojiKeyOffersTheGlobeThenTheOneHandedChoicesThenSettings() {
        val s = Layouts.ITEM_SETTINGS
        assertEquals(listOf(Layouts.ITEM_GLOBE, Hand.LEFT, Hand.NONE, Hand.RIGHT, s), Layouts.emojiStripItems(true, true).toList())
        assertEquals(listOf(Layouts.ITEM_GLOBE, s), Layouts.emojiStripItems(true, false).toList())
        assertEquals(listOf(Hand.LEFT, Hand.NONE, Hand.RIGHT, s), Layouts.emojiStripItems(false, true).toList())
        assertEquals(listOf(s), Layouts.emojiStripItems(false, false).toList())
        // No cell of the strip is mistaken for a one-handed side, and the quick release is never the settings.
        assertTrue(Layouts.ITEM_GLOBE !in listOf(Hand.NONE, Hand.LEFT, Hand.RIGHT))
        assertTrue(s !in listOf(Hand.NONE, Hand.LEFT, Hand.RIGHT, Layouts.ITEM_GLOBE))
    }

    @Test fun theMicSitsRightOfTheSpaceBarInPlainTextOnly() {
        val text = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, showMic = true)
        assertEquals(listOf("MODE_NUM", "EMOJI", "SPACE", "MIC", "RETURN"), names(text[3]))
        assertRowsFill(text)
        val plain = Layouts.build(Page.LETTERS, true, false)[3].first { it.kind == KeyKind.SPACE }.weight
        assertEquals(plain - 1.25f, text[3].first { it.kind == KeyKind.SPACE }.weight, 0.001f)
        for (k in listOf(email, url)) assertTrue(Layouts.build(Page.LETTERS, true, false, k, showMic = true)[3].none { it.kind == KeyKind.MIC })
        assertEquals(names(Layouts.build(Page.LETTERS, true, false)[3]), listOf("MODE_NUM", "EMOJI", "SPACE", "RETURN"))
        // Every typing page keeps the key, so it does not vanish on the numbers page.
        for (page in listOf(Page.NUMBERS, Page.SYMBOLS)) assertTrue(Layouts.build(page, true, false, showMic = true)[3].any { it.kind == KeyKind.MIC })
    }

    @Test fun theGlobeLivesOnTheEmojiKeyNotInTheBottomRow() {
        // With an emoji key the view passes showGlobe = false to the layout; the row has no globe key then.
        val row = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false)[3]
        assertTrue(row.none { it.kind == KeyKind.GLOBE })
        assertRowsFill(Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false))
    }

    @Test fun holdingTheDotOffersDotComFirstThenTheOtherEndings() {
        val dot = Layouts.build(Page.LETTERS, true, false, url)[3].first { it.label == "." }
        assertEquals(listOf(".com", ".org", ".net", ".edu"), dot.alts)
        // Only the endings: letting go at once types .com, and a plain tap still types the dot.
        assertTrue(dot.altsOnly)
    }

    @Test fun theDotsEndingsFollowThePhonesRegion() {
        // Nearest the finger first: the strip grows away from the key, so the last one is the farthest.
        assertEquals(listOf(".com", ".in", ".org", ".net", ".edu", ".\u092d\u093e\u0930\u0924"), Layouts.dotEndings("IN"))
        assertEquals(listOf(".com", ".co.uk", ".org", ".net", ".edu"), Layouts.dotEndings("gb"))
        assertEquals(listOf(".com", ".de", ".org", ".net", ".edu"), Layouts.dotEndings("DE"))
        assertEquals(listOf(".com", ".org", ".net", ".edu", ".us"), Layouts.dotEndings("US"))
        val dot = Layouts.build(Page.LETTERS, true, false, url, "IN")[3].first { it.label == "." }
        assertEquals(Layouts.dotEndings("IN"), dot.alts)
    }

    /** The accent strip over the top row: it fits in portrait, and in landscape it comes down instead of being cut off. */
    @Test fun accentStripOverTheTopRowStaysOnScreen() {
        val d = 3f
        for ((m, clipped) in listOf(Metrics.portrait(d) to false, Metrics.landscape(d) to true, Metrics.portrait(d, 1.16f) to true)) {
            val keyY = m.barH + m.topPad
            val h = m.keyH * 1.15f
            val top = Layouts.popupTop(keyY, h, 10 * d, 0f)
            assertTrue(top >= 0f)
            assertEquals(clipped, keyY - h - 10 * d < 0f)
            if (!clipped) assertEquals(keyY - h - 10 * d, top, 0.01f)
        }
        // A lower row keeps its gap above the key.
        val m = Metrics.landscape(d)
        val secondRow = m.barH + m.topPad + m.keyH + m.vGap
        assertEquals(secondRow - m.keyH * 1.15f - 10 * d, Layouts.popupTop(secondRow, m.keyH * 1.15f, 10 * d, 0f), 0.01f)
    }

    /** One-handed on a 360 dp phone (Galaxy S24): the nine-cell strips of "a" and "o" are wider than the keys. */
    @Test fun aStripWiderThanTheKeyboardShrinksToFit() {
        val d = 3f
        val kbW = 864f
        val inset = 6 * d
        val cell = Layouts.stripCell(34 * d, 9, kbW - 2 * inset)
        assertTrue(cell * 9 <= kbW - 2 * inset + 0.01f)
        val left = Layouts.stripLeft(700f, cell * 9, kbW, inset)
        assertTrue(left >= inset - 0.01f && left + cell * 9 <= kbW - inset + 0.01f)
        // A strip that fits keeps its cells and stays where the key is.
        assertEquals(102f, Layouts.stripCell(102f, 5, kbW - 2 * inset), 0f)
        assertEquals(200f, Layouts.stripLeft(200f, 510f, kbW, inset), 0f)
        // Nothing fits in no width at all, and that must not throw either.
        Layouts.stripLeft(10f, 300f, 0f, inset)
    }
}
