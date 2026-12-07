package com.markfoundry.keyboard.ui

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.inline.InlineContentView

/**
 * The keyboard, with the autofill chips laid over its suggestion bar. The keys are drawn on one canvas, which cannot hold a
 * view, and the chips are views made by the autofill service (a code from a text message, a login), so they sit above it,
 * exactly on the bar, while the keyboard leaves the bar bare underneath.
 */
class KeyboardRoot(context: Context, val keyboard: KeyboardView) : FrameLayout(context) {
    /** The chips, in a row in the middle of the bar. A touch on the bar between them goes nowhere, not to a word underneath. */
    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        visibility = GONE
        setPadding(gap(), 0, gap(), 0)
    }

    init {
        addView(keyboard, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(row, LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        keyboard.onBarChanged = ::place
    }

    private fun density() = resources.displayMetrics.density

    private fun gap() = ChipLook.gapPx(density())

    /** The height a chip should be made at, for the bar as it is now. */
    fun chipHeight() = ChipLook.heightFor(keyboard.barHeightPx().toFloat(), density())

    /** The width chips are made at, and laid out at: see [ChipLook.widthFor]. */
    fun chipWidth(count: Int) = ChipLook.widthFor(count, keyboard.chipsWidthPx(), density())

    /**
     * Replaces the chips on show with these, side by side. They are on screen before this returns: a chip that is not attached to
     * the window within moments is given up by the system, which then takes the whole answer back.
     */
    fun show(chips: List<InlineContentView>) {
        row.removeAllViews()
        val h = chipHeight()
        val w = chipWidth(chips.size)
        chips.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(w, h).apply { if (i > 0) leftMargin = gap() })
        }
        keyboard.setAutofillOffered(true)
        place()
    }

    fun clear() {
        if (row.childCount > 0) row.removeAllViews()
        keyboard.setAutofillOffered(false)
        place()
    }

    /** Puts the row on the bar, or takes it away: the keyboard says whether the bar is showing suggestions at all. */
    private fun place() {
        val lp = row.layoutParams as LayoutParams
        val w = keyboard.chipsWidthPx()
        val h = keyboard.barHeightPx()
        val left = keyboard.barLeftPx()
        if (lp.width != w || lp.height != h || lp.leftMargin != left) {
            lp.width = w; lp.height = h; lp.leftMargin = left
            row.layoutParams = lp
        }
        row.visibility = if (keyboard.autofillCovers) VISIBLE else GONE
    }
}
