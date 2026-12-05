package com.markfoundry.keyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import com.markfoundry.keyboard.Sizing

/**
 * Where the theme picker's tiles go, in plain numbers so it can be tested. Tiles are at least [minTile] wide with [gap]
 * between them. They share the width evenly and wrap into rows of equal length (six accents on a narrow phone make two
 * rows of three, not five and one).
 */
object SwatchLayout {
    fun columns(width: Float, count: Int, minTile: Float, gap: Float): Int {
        if (count <= 0) return 1
        val fit = ((width + gap) / (minTile + gap)).toInt().coerceIn(1, count)
        val rows = (count + fit - 1) / fit
        return (count + rows - 1) / rows
    }

    fun tileWidth(width: Float, columns: Int, gap: Float): Float = (width - gap * (columns - 1)) / columns
    fun rows(count: Int, columns: Int): Int = (count + columns - 1) / columns
    fun left(index: Int, columns: Int, tileWidth: Float, gap: Float): Float = (index % columns) * (tileWidth + gap)
}

/** Lays its children out as [SwatchLayout] says; a row is as tall as its tallest tile. */
class SwatchStrip(context: Context, private val minTile: Int, private val gap: Int) : ViewGroup(context) {
    private var columns = 1
    private var rowHeights = IntArray(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        columns = SwatchLayout.columns(w.toFloat(), childCount, minTile.toFloat(), gap.toFloat())
        val tileW = SwatchLayout.tileWidth(w.toFloat(), columns, gap.toFloat()).toInt()
        rowHeights = IntArray(SwatchLayout.rows(childCount, columns))
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            v.measure(MeasureSpec.makeMeasureSpec(tileW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            rowHeights[i / columns] = maxOf(rowHeights[i / columns], v.measuredHeight)
        }
        setMeasuredDimension(w, rowHeights.sum() + gap * maxOf(0, rowHeights.size - 1))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val tileW = SwatchLayout.tileWidth((r - l).toFloat(), columns, gap.toFloat())
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val row = i / columns
            val top = (0 until row).sumOf { rowHeights[it] + gap }
            val left = SwatchLayout.left(i, columns, tileW, gap.toFloat()).toInt()
            v.layout(left, top, left + v.measuredWidth, top + v.measuredHeight)
        }
    }
}

/** A small drawing of a keyboard in [theme]'s own colours: its backdrop, keys, text marks and return key. */
class ThemePreview(context: Context) : View(context) {
    var theme: Theme? = null
    /** The line round the tile, and a thicker one in [ring] when it is the chosen look. */
    var edge = 0
    var ring = 0
    var chosen = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 0.5f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val t = theme ?: return
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = 2f * d
        val round = 8f * d
        fill.color = t.background
        c.drawRoundRect(inset, inset, w - inset, h - inset, round, round, fill)
        val pad = 7f * d
        val gap = 3f * d
        val keyH = (h - 2 * inset - 2 * pad - 2 * gap) / 3f
        val cell = (w - 2 * inset - 2 * pad - 5 * gap) / 6f
        line.strokeWidth = 1f * d
        for ((row, keys) in ROWS.withIndex()) {
            val top = inset + pad + row * (keyH + gap)
            var x = inset + pad
            for ((span, kind) in keys) {
                val kw = cell * span + gap * (span - 1)
                rect.set(x, top, x + kw, top + keyH)
                fill.color = when (kind) { RETURN -> t.accent; SPECIAL -> t.specialKey; else -> t.letterKey }
                c.drawRoundRect(rect, 2.5f * d, 2.5f * d, fill)
                if (t.outline != 0) { line.color = t.outline; c.drawRoundRect(rect, 2.5f * d, 2.5f * d, line) }
                fill.color = if (kind == RETURN) t.onAccent else t.text
                c.drawRect(rect.centerX() - 2.5f * d, rect.centerY() - 0.7f * d, rect.centerX() + 2.5f * d, rect.centerY() + 0.7f * d, fill)
                x += kw + gap
            }
        }
        line.color = if (chosen) ring else edge
        line.strokeWidth = (if (chosen) 2.5f else 1f) * d
        c.drawRoundRect(inset, inset, w - inset, h - inset, round, round, line)
    }

    private companion object {
        const val LETTER = 0
        const val SPECIAL = 1
        const val RETURN = 2
        /** Each key as its width in letter keys and its kind: two rows of letters, then shift, three letters and return. */
        val ROWS = listOf(
            List(6) { 1 to LETTER },
            List(6) { 1 to LETTER },
            listOf(1 to SPECIAL, 1 to LETTER, 1 to LETTER, 1 to LETTER, 2 to RETURN),
        )
    }
}

/** One accent as a round chip in the colour it takes in the current look, with a tick when it is the chosen one. */
class AccentDot(context: Context) : View(context) {
    var theme: Theme? = null
    var chosen = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), Sizing.px(MIN_DP, resources.displayMetrics.density))
    }

    override fun onDraw(c: Canvas) {
        val t = theme ?: return
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        fill.color = t.accent
        c.drawCircle(cx, cy, 17f * d, fill)
        if (!chosen) return
        tick.color = t.onAccent
        tick.strokeWidth = 2.4f * d
        path.reset()
        path.moveTo(cx - 6f * d, cy + 0.5f * d)
        path.lineTo(cx - 2f * d, cy + 4.5f * d)
        path.lineTo(cx + 6.5f * d, cy - 4.5f * d)
        c.drawPath(path, tick)
    }

    companion object {
        /** A touch target of at least 48 dp. */
        const val MIN_DP = 48
    }
}
