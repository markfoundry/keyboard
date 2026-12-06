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

    /** Holding the emoji key and letting go without sliding must be safe: it never hands the phone to another keyboard. */
    @Test fun lettingGoOfTheEmojiStripAtOnceOnlyTakesTheGlobeWhenItChangesLanguage() {
        val withGlobe = Layouts.emojiStripItems(true, true, true)
        assertEquals("two languages: the globe, as before", 0, Layouts.emojiStripStart(withGlobe, Hand.NONE, manyLanguages = true))
        assertEquals("one language: the globe would be the next keyboard, so nothing", -1, Layouts.emojiStripStart(withGlobe, Hand.NONE, manyLanguages = false))
        assertEquals(-1, Layouts.emojiStripStart(Layouts.emojiStripItems(true, false), Hand.NONE, manyLanguages = false))
        // Without the globe: the side already in use, which changes nothing; never the clipboard or the settings.
        val hands = Layouts.emojiStripItems(false, true, true)
        assertEquals(Hand.RIGHT, hands[Layouts.emojiStripStart(hands, Hand.RIGHT, manyLanguages = false)])
        assertEquals(-1, Layouts.emojiStripStart(Layouts.emojiStripItems(false, false, true), Hand.NONE, manyLanguages = false))
    }

    @Test fun aFingerThatLeavesTheEmojiStripChoosesNothing() {
        // Five cells of 100 from x = 20; the zone is the strip and its key (y 0..300) with slack already added.
        fun at(x: Float, y: Float, rtl: Boolean = false) = Layouts.stripItemAt(x, y, 20f, 100f, 5, rtl, 0f, 0f, 540f, 300f)
        assertEquals(0, at(30f, 250f)) // resting on the key, under the first cell
        assertEquals(2, at(260f, 100f))
        assertEquals(4, at(530f, 100f)) // just past the last cell, inside the slack
        assertEquals("far to the right", -1, at(560f, 100f))
        assertEquals("above the strip", -1, at(260f, -1f))
        assertEquals("below the key", -1, at(260f, 301f))
        assertEquals("back on the strip it is chosen again", 3, at(350f, 100f))
        assertEquals("a strip that grows to the left counts from its right end", 4, at(30f, 100f, rtl = true))
        assertEquals(-1, Layouts.stripItemAt(30f, 100f, 20f, 100f, 0, false, 0f, 0f, 540f, 300f))
    }

    /**
     * The first cell (the globe) sits right above the emoji key, so a finger that only trembles on the key must not
     * choose it: with one language that would hand the phone to another keyboard.
     */
    @Test fun aFingerStillOnTheEmojiKeyKeepsTheChoiceTheStripOpenedWith() {
        val d = 2.625f
        // The key at x 150..250, y 2100..2230; five cells of 137 from x 160, the strip at y 1930..2080; 28 dp of slack.
        val slack = 28 * d
        fun choice(x: Float, y: Float, rest: Int, rtl: Boolean = false) = Layouts.stripChoice(
            x, y, rest, 150f, 2100f, 250f, 2230f, 8 * d, 160f, 137f, 5, rtl,
            150f - slack, 1930f - slack, 845f + slack, 2230f + slack,
        )
        val downX = 203f; val downY = 2185f
        for (rest in listOf(-1, 0, 2)) { // one language: nothing; many: the globe; no globe: the side in use
            for ((dx, dy) in listOf(0f to 0f, 1f to 1f, 3f to 2f, -3f to -2f, 7 * d to 0f, 0f to -7 * d)) {
                assertEquals("rest $rest moved $dx,$dy", rest, choice(downX + dx, downY + dy, rest))
            }
            assertEquals("the edge of the key, inside the tolerance", rest, choice(250f + 7 * d, 2100f - 7 * d, rest))
            // On the strip, off the key: the cell under the finger, whatever the strip opened with.
            assertEquals(0, choice(203f, 2000f, rest))
            assertEquals(1, choice(360f, 2000f, rest))
            assertEquals(4, choice(800f, 2000f, rest))
            assertEquals("beside the key, under the second cell", 1, choice(320f, 2185f, rest))
            assertEquals("far off the strip", -1, choice(203f, 1700f, rest))
            assertEquals(-1, choice(1000f, 2000f, rest))
            assertEquals("mirrored: the cell nearest a key on the right is the last one", 0, choice(800f, 2000f, rest, rtl = true))
            assertEquals(4, choice(203f, 2000f, rest, rtl = true))
        }
    }

    @Test fun theBottomRowHasNothingBesideTheSpaceBarButItsOwnKeys() {
        // The microphone lives in the suggestion bar, away from the space bar, so a slipped thumb cannot hit it.
        for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS))
            assertEquals(listOf(if (page == Page.LETTERS) "MODE_NUM" else "MODE_ABC", "EMOJI", "SPACE", "RETURN"), names(Layouts.build(page, true, false)[3]))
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
