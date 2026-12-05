package com.markfoundry.keyboard.ui

import com.markfoundry.keyboard.engine.Clip
import com.markfoundry.keyboard.engine.ClipboardHistory

/** What the clipboard page needs from the rest of the keyboard. Every answer is read fresh, never remembered by the view. */
interface ClipboardHost {
    /** The page, and the way into it, may be shown right now (history on, phone unlocked, not a password field). */
    fun available(): Boolean
    /** The clips to list: pinned first, then the rest, each newest first. Empty whenever [available] is not. */
    fun items(): List<Clip>
    /** Types the clip in. True when it went in, and the page closes. */
    fun pick(id: Long): Boolean
    /** Pins a clip or unpins it. False when the clip could not be pinned because the limit is reached. */
    fun togglePin(id: Long): Boolean
    fun remove(id: Long)
    /** The header's Clear: every clip that is not pinned. */
    fun clear()
}

/**
 * The clipboard page's geometry and finger handling, in plain numbers (pixels) so it can be tested: a header with a Clear
 * button, then rows that scroll. Each row has a body (tap to paste), a pin and a delete button, all at least 48 dp wide
 * and as tall as the row. A swipe to the left deletes a row. The view feeds it touches and draws from what it reports.
 */
class ClipboardPage(private val density: Float, private val slop: Float) {
    private fun dp(v: Float) = v * density

    var count = 0
        private set
    var scrollY = 0f
        private set
    private var width = 0f
    private var top = 0f
    private var bottom = 0f
    var headerH = 0f
        private set

    /** The finger now on a row's part, for the pressed look; and the row being swiped away and how far it has moved. */
    var pressedRow = -1
        private set
    var pressedPart = NONE
        private set
    var swipeRow = -1
        private set
    var swipeDx = 0f
        private set
    /** A short message in the header's place (the pin limit), or null. */
    var notice: String? = null

    private var active = false
    private var downX = 0f
    private var downY = 0f
    private var downScroll = 0f
    private var row = -1
    private var part = NONE
    private var axis = AXIS_NONE

    /** What the last finger lifted from did: [up] returned its action, on this row; true when it had scrolled the list. */
    var actionRow = -1
        private set
    var scrolled = false
        private set

    /** The page between the bar's top and [bottom], [width] wide; the header is the bar, at least 48 dp tall. */
    fun layout(width: Float, barH: Float, bottom: Float) {
        this.width = width
        headerH = maxOf(barH, dp(TARGET_DP))
        top = headerH
        this.bottom = bottom
        scrollY = scrollY.coerceIn(0f, maxScroll())
    }

    fun setCount(n: Int) {
        count = n
        scrollY = scrollY.coerceIn(0f, maxScroll())
    }

    /** A freshly opened page starts at the top with nothing pressed. */
    fun reset() {
        scrollY = 0f
        active = false
        notice = null
        endGesture()
    }

    val pitch get() = dp(PITCH_DP)
    val targetW get() = dp(TARGET_DP)
    val listH get() = bottom - top
    fun maxScroll() = (count * pitch - listH).coerceAtLeast(0f)
    fun scrollBy(dy: Float) { scrollY = (scrollY + dy).coerceIn(0f, maxScroll()) }
    fun scrollTo(y: Float) { scrollY = y.coerceIn(0f, maxScroll()) }

    // ---- where things are (the keys' frame, x from the keyboard's left edge) ----

    val cardLeft get() = dp(MARGIN_DP)
    val cardRight get() = width - dp(MARGIN_DP)
    val deleteLeft get() = cardRight - targetW
    val pinLeft get() = deleteLeft - targetW
    val clearLeft get() = width - dp(CLEAR_DP)
    fun rowTop(i: Int) = top + i * pitch - scrollY
    fun cardTop(i: Int) = rowTop(i) + dp(CARD_GAP_DP)
    fun cardBottom(i: Int) = rowTop(i) + pitch - dp(CARD_GAP_DP)
    /** The rows that show at all, for drawing and for the screen reader's nodes. */
    fun firstVisible() = Math.floor((scrollY / pitch).toDouble()).toInt().coerceAtLeast(0)
    fun lastVisible() = minOf(count - 1, Math.ceil(((scrollY + listH) / pitch).toDouble()).toInt() - 1)
    fun visible(i: Int) = rowTop(i) + pitch > top && rowTop(i) < bottom
    fun boundsTop(i: Int) = maxOf(top, rowTop(i))
    fun boundsBottom(i: Int) = minOf(bottom, rowTop(i) + pitch)

    fun rowAt(y: Float): Int {
        if (y < top || y >= bottom) return -1
        return Math.floor(((y - top + scrollY) / pitch).toDouble()).toInt().takeIf { it in 0 until count } ?: -1
    }

    fun partAt(x: Float): Int = when {
        x >= deleteLeft -> DELETE
        x >= pinLeft -> PIN
        else -> BODY
    }

    // ---- fingers ----

    fun down(x: Float, y: Float) {
        active = true
        downX = x; downY = y; downScroll = scrollY
        axis = AXIS_NONE
        swipeRow = -1; swipeDx = 0f
        if (y < top) { row = -1; part = if (x >= clearLeft) CLEAR else NONE }
        else { row = rowAt(y); part = if (row >= 0) partAt(x) else NONE }
        pressedRow = row; pressedPart = part
    }

    /** True when something changed on screen. Past the slop the touch stops being a tap and becomes a scroll or a swipe. */
    fun move(x: Float, y: Float): Boolean {
        if (!active) return false
        val dx = x - downX
        val dy = y - downY
        var changed = false
        if (axis == AXIS_NONE) {
            if (maxOf(Math.abs(dx), Math.abs(dy)) <= slop) return false
            axis = when {
                downY < top -> AXIS_CANCEL
                row >= 0 && dx < 0 && Math.abs(dx) > Math.abs(dy) -> AXIS_SWIPE
                Math.abs(dy) >= Math.abs(dx) -> AXIS_SCROLL
                else -> AXIS_CANCEL
            }
            pressedRow = -1; pressedPart = NONE
            if (axis == AXIS_SWIPE) swipeRow = row
            changed = true
        }
        when (axis) {
            AXIS_SCROLL -> scrollY = (downScroll - dy).coerceIn(0f, maxScroll())
            AXIS_SWIPE -> swipeDx = minOf(0f, dx)
        }
        return changed || axis == AXIS_SCROLL || axis == AXIS_SWIPE
    }

    /** The finger lifted: [BODY] (paste), [PIN], [DELETE] or [CLEAR], on row [actionRow]; [NONE] for anything else. */
    fun up(cancel: Boolean): Int {
        val result = when {
            !active || cancel -> NONE
            axis == AXIS_NONE -> part
            axis == AXIS_SWIPE && -swipeDx >= width * SWIPE_COMMIT -> DELETE
            else -> NONE
        }
        actionRow = if (axis == AXIS_SWIPE) swipeRow else row
        scrolled = active && !cancel && axis == AXIS_SCROLL
        active = false
        endGesture()
        return result
    }

    private fun endGesture() {
        pressedRow = -1; pressedPart = NONE
        swipeRow = -1; swipeDx = 0f
        axis = AXIS_NONE
    }

    companion object {
        const val NONE = 0
        const val BODY = 1
        const val PIN = 2
        const val DELETE = 3
        const val CLEAR = 4
        const val TITLE = "Clipboard"
        const val CLEAR_LABEL = "Clear"
        const val EMPTY = "Nothing copied yet"
        const val PIN_FULL = "You can pin up to ${ClipboardHistory.MAX_PINS} clips"

        /** One row's height with its gap, the width of its pin and delete buttons (a touch target), and the card's margins. */
        const val PITCH_DP = 56f
        const val TARGET_DP = 48f
        const val CARD_GAP_DP = 3f
        const val MARGIN_DP = 10f
        const val CLEAR_DP = 96f
        /** How far across a swipe must go, as a share of the width, to delete the row. */
        const val SWIPE_COMMIT = 0.35f

        private const val AXIS_NONE = 0
        private const val AXIS_SCROLL = 1
        private const val AXIS_SWIPE = 2
        private const val AXIS_CANCEL = 3
    }
}
