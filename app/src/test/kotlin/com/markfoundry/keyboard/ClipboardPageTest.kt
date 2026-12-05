package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.ui.ClipboardPage
import com.markfoundry.keyboard.ui.KeyA11y
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPageTest {
    private val d = 2.625f
    private val m = Metrics.portrait(d)
    private val width = 411 * d
    private val slop = 8f * d
    private fun page(count: Int = 10, metrics: Metrics = m) = ClipboardPage(d, slop).apply {
        layout(width, metrics.barH, metrics.emojiBottom(d))
        setCount(count)
    }

    private fun ClipboardPage.tap(x: Float, y: Float): Int { down(x, y); return up(false) }
    private fun ClipboardPage.rowY(i: Int) = rowTop(i) + pitch / 2f

    @Test fun everyTouchTargetIsAtLeast48dpUprightAndOnItsSide() {
        for (metrics in listOf(m, Metrics.portrait(d, 0.86f), Metrics.landscape(d))) {
            val p = page(metrics = metrics)
            assertTrue(p.pitch >= 48 * d)
            assertTrue(p.targetW >= 48 * d)
            assertTrue(p.headerH >= 48 * d)
            assertTrue(width - p.clearLeft >= 48 * d)
            assertTrue(p.deleteLeft - p.pinLeft >= 48 * d)
            assertTrue(p.listH > p.pitch) // at least one whole row shows
        }
    }

    @Test fun aTapOnTheBodyThePinTheXOrClearIsTheMatchingAction() {
        val p = page()
        assertEquals(ClipboardPage.BODY, p.tap(p.cardLeft + 20f, p.rowY(1)))
        assertEquals(1, p.actionRow)
        assertEquals(ClipboardPage.PIN, p.tap(p.pinLeft + 5f, p.rowY(2)))
        assertEquals(ClipboardPage.DELETE, p.tap(p.deleteLeft + 5f, p.rowY(0)))
        assertEquals(ClipboardPage.CLEAR, p.tap(width - 10f, p.headerH / 2f))
        assertEquals(ClipboardPage.NONE, p.tap(10f, p.headerH / 2f)) // the title is no button
        assertEquals(ClipboardPage.NONE, page(0).tap(40f, m.barH + 30f * d)) // an empty list has nothing to tap
    }

    @Test fun aSwipeToTheLeftDeletesOnlyWhenItGoesFarEnoughAndNotToTheRight() {
        val p = page()
        val y = p.rowY(2)
        p.down(width - 40f, y); p.move(width - 40f - slop - 1f, y)
        assertEquals(2, p.swipeRow)
        p.move(width * 0.5f, y)
        assertEquals(ClipboardPage.DELETE, p.up(false))
        assertEquals(2, p.actionRow)

        p.down(width - 40f, y); p.move(width * 0.8f, y)
        assertEquals(ClipboardPage.NONE, p.up(false)) // let go too early: the row stays

        p.down(40f, y); p.move(width * 0.9f, y)
        assertEquals(-1, p.swipeRow) // to the right is no swipe
        assertEquals(ClipboardPage.NONE, p.up(false))
    }

    @Test fun draggingUpAndDownScrollsWithinTheListAndIsNeverATap() {
        val p = page(count = 20)
        val y = p.rowY(1)
        p.down(100f, y); p.move(100f, y - 3 * p.pitch)
        assertEquals(ClipboardPage.NONE, p.up(false))
        assertTrue(p.scrolled)
        assertEquals(3 * p.pitch, p.scrollY, 0.5f)
        p.down(100f, y); p.move(100f, y + 100 * p.pitch)
        p.up(false)
        assertEquals(0f, p.scrollY, 0f)
        p.scrollBy(1e6f)
        assertEquals(20 * p.pitch - p.listH, p.scrollY, 0.5f)
    }

    @Test fun theClipboardNodesNeverMeetTheKeysTheBarOrTheEmojiPage() {
        val ids = arrayListOf(KeyA11y.CLIP_TITLE, KeyA11y.CLIP_EMPTY, KeyA11y.CLIP_CLEAR)
        for (row in 0 until KeyA11y.MAX_CLIP_ROWS) for (part in ClipboardPage.BODY..ClipboardPage.DELETE) {
            val id = KeyA11y.clipNodeId(row, part)
            assertEquals(row, KeyA11y.clipRowOf(id))
            assertEquals(part, KeyA11y.clipPartOf(id))
            ids += id
        }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { KeyA11y.isClipNode(it) && !KeyA11y.isKey(it) && !KeyA11y.isSuggestion(it) && it >= 300 })
        for (other in listOf(KeyA11y.SEARCH_PILL, KeyA11y.BAR_MIC, KeyA11y.CLIP, KeyA11y.BAR_RETURN, KeyA11y.keyId(3, 31))) assertFalse(KeyA11y.isClipNode(other))
        assertEquals("paste sample clip, pinned", KeyA11y.describeClip(ClipboardPage.BODY, "sample clip\nsecond", true))
        assertEquals("unpin sample clip", KeyA11y.describeClip(ClipboardPage.PIN, "sample clip\nsecond", true)) // which row's button
        assertEquals("delete sample clip", KeyA11y.describeClip(ClipboardPage.DELETE, " sample clip", false))
        assertEquals(ClipboardHistory.MAX_ITEMS + ClipboardHistory.MAX_PINS, KeyA11y.MAX_CLIP_ROWS)
    }

    @Test fun aScreenReaderOpensTheClipboardFromTheEmojiKeyOnlyWhenTheStripWouldOfferIt() {
        fun items(kind: KeyKind, globe: Boolean, clipboard: Boolean) = KeyA11y.keyActions(kind, globe, clipboard).map { it.item }
        assertEquals(listOf(Layouts.ITEM_GLOBE, Layouts.ITEM_CLIPBOARD), items(KeyKind.EMOJI, true, true))
        assertEquals(listOf(Layouts.ITEM_SETTINGS), items(KeyKind.EMOJI, false, false)) // locked, a password field or the switch off
        assertEquals(emptyList<Int>(), items(KeyKind.CHAR, true, true))
        val (hold, clip) = KeyA11y.keyActions(KeyKind.EMOJI, false, true)
        assertEquals("Clipboard", clip.label)
        assertTrue(hold.id != clip.id)
    }

    @Test fun theEmojiKeyStripOffersTheClipboardBesideTheGearOnlyWhenTheHistoryMayShow() {
        val g = Layouts.ITEM_GLOBE
        val c = Layouts.ITEM_CLIPBOARD
        val s = Layouts.ITEM_SETTINGS
        assertEquals(listOf(g, c, s), Layouts.emojiStripItems(true, false, true).toList())
        assertEquals(listOf(g, s), Layouts.emojiStripItems(true, false, false).toList()) // hidden: locked, password, switch off
        assertTrue(c !in listOf(0, 1, 2, g, s)) // never taken for a one-handed side, the globe or the gear
    }

    @Test fun theClipboardPageHasOnlyAbcAndDeleteAndTheGapBetweenThemIsNoKey() {
        val rows = Layouts.build(Page.CLIPBOARD, showEmoji = true, showGlobe = false)
        assertEquals(listOf(KeyKind.MODE_ABC, KeyKind.SPACER, KeyKind.DELETE), rows[3].map { it.kind })
        assertEquals(10f, rows[3].sumOf { it.weight.toDouble() }.toFloat(), 0.001f)
        Layouts.place(rows, width, m)
        val gap = rows[3][1]
        assertNull(Layouts.hitKey(rows, m, gap.x + gap.w / 2f, gap.y + gap.h / 2f, pad = true)) // a slip between them presses nothing
        assertEquals(KeyKind.DELETE, Layouts.hitKey(rows, m, width - 5f, gap.y + 5f, pad = true)?.kind)
    }
}
