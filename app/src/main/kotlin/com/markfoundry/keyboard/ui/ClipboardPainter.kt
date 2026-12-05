package com.markfoundry.keyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.markfoundry.keyboard.engine.Clip

/**
 * Draws the clipboard page for [ClipboardPage]: the header, a card per clip (two lines of its text, a pin and an x) and
 * the empty message. Every colour comes from the [Theme] it is handed. The text layouts are built once per clip and
 * reused while the list scrolls; [forget] drops them when the list or the width changes.
 */
class ClipboardPainter(context: Context, private val density: Float) {
    private fun dp(v: Float) = v * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.7f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(17f); isFakeBoldText = true }
    private val button = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(16f); textAlign = Paint.Align.RIGHT }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(14.5f) }
    private val empty = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(16f); textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val layouts = HashMap<Long, StaticLayout>()

    init {
        val font = Fonts.get(context).regular
        for (p in listOf(head, button, body, empty)) p.typeface = font
    }

    fun forget() = layouts.clear()

    /** [clearOn]: there is something Clear would remove. [radius] and [shadowDy] are the keys' own, so the cards match them. */
    fun draw(c: Canvas, page: ClipboardPage, rows: List<Clip>, theme: Theme, width: Float, clearOn: Boolean, radius: Float, shadowDy: Float) {
        drawHeader(c, page, theme, width, clearOn)
        c.save()
        c.clipRect(0f, page.headerH, width, page.headerH + page.listH)
        if (rows.isEmpty()) {
            empty.color = theme.subtleText
            c.drawText(ClipboardPage.EMPTY, width / 2f, page.headerH + page.listH / 2f - (empty.ascent() + empty.descent()) / 2f, empty)
        }
        for (i in page.firstVisible()..minOf(page.lastVisible(), rows.size - 1)) drawRow(c, page, rows[i], i, theme, radius, shadowDy)
        c.restore()
    }

    private fun drawHeader(c: Canvas, page: ClipboardPage, theme: Theme, width: Float, clearOn: Boolean) {
        val cy = page.headerH / 2f
        head.color = theme.text
        c.drawText(page.notice ?: ClipboardPage.TITLE, page.cardLeft + dp(6f), cy - (head.ascent() + head.descent()) / 2f, head)
        val pressed = page.pressedPart == ClipboardPage.CLEAR
        if (pressed) {
            rect.set(page.clearLeft, dp(6f), width - dp(6f), page.headerH - dp(6f))
            fill.color = theme.pressedBar
            c.drawRoundRect(rect, dp(8f), dp(8f), fill)
        }
        // The accent ink is too faint on the pressed bar, so a pressed control takes the text colour.
        button.color = when { !clearOn -> theme.subtleText; pressed -> theme.text; else -> theme.accentInk }
        c.drawText(ClipboardPage.CLEAR_LABEL, width - dp(18f), cy - (button.ascent() + button.descent()) / 2f, button)
    }

    private fun drawRow(c: Canvas, page: ClipboardPage, clip: Clip, i: Int, theme: Theme, radius: Float, shadowDy: Float) {
        val dx = if (page.swipeRow == i) page.swipeDx else 0f
        // A row being swiped away fades as it goes.
        val alpha = (255 * (1f - minOf(1f, -dx / (page.cardRight * 0.5f)) * 0.7f)).toInt()
        val top = page.cardTop(i)
        val bottom = page.cardBottom(i)
        val cy = (top + bottom) / 2f
        fill.color = theme.keyShadow
        fill.alpha = alpha
        c.drawRoundRect(page.cardLeft + dx, top + shadowDy, page.cardRight + dx, bottom + shadowDy, radius, radius, fill)
        fill.color = if (page.pressedRow == i && page.pressedPart == ClipboardPage.BODY) theme.specialKey else theme.letterKey
        fill.alpha = alpha
        c.drawRoundRect(page.cardLeft + dx, top, page.cardRight + dx, bottom, radius, radius, fill)

        val x = page.cardLeft + dx + dp(14f)
        val text = layoutFor(clip, (page.pinLeft - dp(6f) - page.cardLeft - dp(14f)).toInt().coerceAtLeast(1))
        body.color = theme.text
        body.alpha = alpha
        c.save()
        c.translate(x, cy - text.height / 2f)
        text.draw(c)
        c.restore()

        val pinX = (page.pinLeft + page.deleteLeft) / 2f + dx
        val delX = (page.deleteLeft + page.cardRight) / 2f + dx
        val pinPressed = page.pressedRow == i && page.pressedPart == ClipboardPage.PIN
        if (pinPressed) drawPressed(c, pinX, cy, theme, alpha)
        if (page.pressedRow == i && page.pressedPart == ClipboardPage.DELETE) drawPressed(c, delX, cy, theme, alpha)
        drawPin(c, pinX, cy, clip.pinned, when { !clip.pinned -> theme.subtleText; pinPressed -> theme.text; else -> theme.accentInk }, alpha)
        drawX(c, delX, cy, theme.subtleText, alpha)
    }

    private fun drawPressed(c: Canvas, cx: Float, cy: Float, theme: Theme, alpha: Int) {
        fill.color = theme.pressedBar
        fill.alpha = alpha
        c.drawCircle(cx, cy, dp(18f), fill)
    }

    private fun layoutFor(clip: Clip, width: Int): StaticLayout = layouts.getOrPut(clip.id) {
        val t = clip.text.trimStart().take(PREVIEW_CHARS)
        StaticLayout.Builder.obtain(t, 0, t.length, body, width)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
    }

    /** A drawing pin: a head, a body and a needle, the body filled when the clip is pinned. */
    private fun drawPin(c: Canvas, cx: Float, cy: Float, pinned: Boolean, color: Int, alpha: Int) {
        line.color = color
        line.alpha = alpha
        c.drawLine(cx - dp(4.5f), cy - dp(7f), cx + dp(4.5f), cy - dp(7f), line)
        c.drawLine(cx - dp(2.6f), cy - dp(7f), cx - dp(2.6f), cy - dp(1f), line)
        c.drawLine(cx + dp(2.6f), cy - dp(7f), cx + dp(2.6f), cy - dp(1f), line)
        c.drawLine(cx - dp(5.5f), cy - dp(1f), cx + dp(5.5f), cy - dp(1f), line)
        c.drawLine(cx, cy - dp(1f), cx, cy + dp(7.5f), line)
        if (pinned) {
            fill.color = color
            fill.alpha = alpha
            c.drawRect(cx - dp(2.6f), cy - dp(7f), cx + dp(2.6f), cy - dp(1f), fill)
        }
    }

    private fun drawX(c: Canvas, cx: Float, cy: Float, color: Int, alpha: Int) {
        line.color = color
        line.alpha = alpha
        c.drawLine(cx - dp(5f), cy - dp(5f), cx + dp(5f), cy + dp(5f), line)
        c.drawLine(cx - dp(5f), cy + dp(5f), cx + dp(5f), cy - dp(5f), line)
    }

    private companion object {
        /** More than two lines of the widest keyboard can hold: the layout never measures a 5000-character clip. */
        const val PREVIEW_CHARS = 300
    }
}
