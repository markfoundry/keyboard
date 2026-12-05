package com.markfoundry.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.util.LruCache
import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex

/**
 * The scrolling emoji page: nine sections (Frequently Used plus the eight groups) laid out in columns of up to five
 * cells of about 30 dp, scrolling sideways, as dense as the iPhone's. Pictures come from the phone's own emoji font;
 * each one is drawn once into a small bitmap and reused, so flinging only copies bitmaps.
 */
class EmojiGrid(private val density: Float) {
    private fun dp(v: Float) = v * density

    private var recents: List<String> = emptyList()
    private var byChar: Map<String, Emoji> = emptyMap()
    private var groups: List<List<Emoji>> = emptyList()
    private var slots: Array<Emoji?> = emptyArray()
    private val colStart = IntArray(SECTIONS + 1)

    var scrollX = 0f
    private var width = 0f
    private var top = 0f
    private var cellW = 1f
    private var cellH = 1f
    /** Rows in a column: as many as the page's height holds (see [rowsFor]). */
    private var rows = 3

    private var glyphSize = dp(36f).toInt()
    private val emojiPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(28f) }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(11f); isFakeBoldText = true; letterSpacing = 0.08f }
    private val cache = LruCache<String, Bitmap>(CACHE_SIZE)

    fun setData(index: EmojiIndex, recentList: List<String>) {
        groups = index.groups
        byChar = index.groups.flatten().associateBy { it.char }
        recents = recentList
        rebuild()
    }

    fun setRecents(list: List<String>) {
        recents = list
        rebuild()
    }

    val hasData get() = groups.isNotEmpty()

    private fun rebuild() {
        val sections = ArrayList<List<Emoji>>(SECTIONS)
        sections += recents.map { byChar[it] ?: Emoji(it, it, "", emptyList()) }
        for (g in 0 until SECTIONS - 1) sections += groups.getOrElse(g) { emptyList() }
        var col = 0
        for ((s, list) in sections.withIndex()) {
            colStart[s] = col
            col += (list.size + rows - 1) / rows
        }
        colStart[SECTIONS] = col
        slots = arrayOfNulls(col * rows)
        for ((s, list) in sections.withIndex()) for ((i, e) in list.withIndex()) slots[(colStart[s] + i / rows) * rows + i % rows] = e
        scrollX = scrollX.coerceIn(0f, maxScroll())
    }

    fun layout(width: Float, top: Float, bottom: Float) {
        this.width = width
        this.top = top
        val n = rowsFor(bottom - top, density)
        cellH = (bottom - top) / n
        cellW = width / columnsFor(width, cellH)
        // The pictures are sized to the cells, so a new size redraws them.
        val text = minOf(cellH, cellW) * 0.8f
        if (text > 0f && text != emojiPaint.textSize) {
            emojiPaint.textSize = text
            glyphSize = Math.ceil(text * 1.3).toInt().coerceAtLeast(1)
            cache.evictAll()
        }
        if (n != rows) { rows = n; rebuild() }
        scrollX = scrollX.coerceIn(0f, maxScroll())
    }

    fun maxScroll(): Float = (colStart[SECTIONS] * cellW - width).coerceAtLeast(0f)

    fun scrollBy(dx: Float) { scrollX = (scrollX + dx).coerceIn(0f, maxScroll()) }

    fun sectionStartX(section: Int): Float = (colStart[section] * cellW).coerceIn(0f, maxScroll())

    /** The section currently at the left edge, for highlighting its tab. */
    fun currentSection(): Int = sectionOfColumn((scrollX / cellW + 0.5f).toInt())

    private fun sectionOfColumn(col: Int): Int {
        for (s in 0 until SECTIONS) if (col >= colStart[s] && col < colStart[s + 1]) return s
        return if (col < 0) 0 else SECTIONS - 1
    }

    fun emojiAt(x: Float, y: Float): Emoji? {
        val row = ((y - top) / cellH).toInt()
        val col = ((x + scrollX) / cellW).toInt()
        if (row !in 0 until rows || col < 0) return null
        return slots.getOrNull(col * rows + row)
    }

    /** The on-screen cell holding the emoji at (x, y), for anchoring the skin-tone strip. */
    fun cellRect(x: Float, y: Float, out: RectF) {
        val row = ((y - top) / cellH).toInt().coerceIn(0, rows - 1)
        val col = ((x + scrollX) / cellW).toInt()
        out.set(col * cellW - scrollX, top + row * cellH, (col + 1) * cellW - scrollX, top + (row + 1) * cellH)
    }

    fun glyph(s: String): Bitmap {
        cache.get(s)?.let { return it }
        val b = Bitmap.createBitmap(glyphSize, glyphSize, Bitmap.Config.ARGB_8888)
        Canvas(b).drawText(s, glyphSize / 2f, glyphSize / 2f - (emojiPaint.ascent() + emojiPaint.descent()) / 2f, emojiPaint)
        cache.put(s, b)
        return b
    }

    fun drawGlyph(c: Canvas, s: String, cx: Float, cy: Float) {
        c.drawBitmap(glyph(s), cx - glyphSize / 2f, cy - glyphSize / 2f, null)
    }

    fun draw(c: Canvas, theme: Theme) {
        val first = Math.floor((scrollX / cellW).toDouble()).toInt().coerceAtLeast(0)
        val last = Math.ceil(((scrollX + width) / cellW).toDouble()).toInt()
        for (col in first..last) for (row in 0 until rows) {
            val e = slots.getOrNull(col * rows + row) ?: continue
            drawGlyph(c, e.char, col * cellW - scrollX + cellW / 2f, top + row * cellH + cellH / 2f)
        }
        labelPaint.color = theme.subtleText
        c.drawText(SECTION_NAMES[sectionOfColumn(first)], dp(12f), top - dp(7f), labelPaint)
    }

    companion object {
        const val SECTIONS = 9
        /** The cell height the grid aims for, and how much wider than tall a cell is. */
        private const val CELL_DP = 30f
        private const val CELL_ASPECT = 1.15f
        private const val CACHE_SIZE = 220

        /** Rows for a grid [height] pixels tall: about 30 dp each, three to five (five upright, fewer when short). */
        fun rowsFor(height: Float, density: Float): Int = Math.round(height / (CELL_DP * density)).coerceIn(3, 5)

        /** Whole columns across [width] for cells [cellH] tall, each a little wider than tall. */
        fun columnsFor(width: Float, cellH: Float): Int = Math.round(width / (cellH * CELL_ASPECT)).coerceAtLeast(6)
        val SECTION_NAMES = listOf(
            "FREQUENTLY USED", "SMILEYS & PEOPLE", "ANIMALS & NATURE", "FOOD & DRINK", "ACTIVITY", "TRAVEL & PLACES",
            "OBJECTS", "SYMBOLS", "FLAGS",
        )
    }
}
