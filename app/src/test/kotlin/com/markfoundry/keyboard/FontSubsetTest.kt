package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Page
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shipped Inter file is a subset (assets/fonts/README.txt): it must still hold everything the keyboard draws. */
class FontSubsetTest {
    private val bytes = ByteBuffer.wrap(File("src/main/assets/fonts/Inter.ttf").readBytes())

    /** Table tag to offset, read from the sfnt table directory. */
    private val tables: Map<String, Int> = run {
        val count = bytes.getShort(4).toInt() and 0xFFFF
        (0 until count).associate { i ->
            val rec = 12 + 16 * i
            String(ByteArray(4) { bytes.get(rec + it) }, Charsets.US_ASCII) to bytes.getInt(rec + 8)
        }
    }

    private fun u16(at: Int) = bytes.getShort(at).toInt() and 0xFFFF

    /** Every code point of the Windows Unicode cmap subtables (format 4 and 12). */
    private fun codePoints(): Set<Int> {
        val cmap = tables.getValue("cmap")
        val out = HashSet<Int>()
        for (i in 0 until u16(cmap + 2)) {
            val rec = cmap + 4 + 8 * i
            if (u16(rec) != 3) continue
            val sub = cmap + bytes.getInt(rec + 4)
            when (u16(sub)) {
                4 -> {
                    val segs = u16(sub + 6) / 2
                    for (s in 0 until segs) {
                        val end = u16(sub + 14 + 2 * s)
                        val start = u16(sub + 16 + 2 * segs + 2 * s)
                        for (c in start..end) if (c != 0xFFFF) out += c
                    }
                }
                12 -> for (g in 0 until bytes.getInt(sub + 12)) {
                    val at = sub + 16 + 12 * g
                    for (c in bytes.getInt(at)..bytes.getInt(at + 4)) out += c
                }
            }
        }
        return out
    }

    /** Everything the keys, their pop-up alternates and the shifted forms show. */
    private fun drawnText(): Set<String> {
        val out = HashSet<String>()
        val sets = listOf(KeySet.TEXT, KeySet(FieldKind.EMAIL), KeySet(FieldKind.URL), KeySet(FieldKind.NUMBER),
            KeySet(FieldKind.NUMBER, decimal = true, signed = true), KeySet(FieldKind.PHONE))
        for (lang in Languages.all) for (keys in sets) for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS)) for (emoji in listOf(true, false)) {
            for (row in Layouts.build(page, showEmoji = emoji, showGlobe = !emoji, keys = keys, lang = lang)) for (k in row) {
                // The emoji tabs are drawn by the phone's own colour emoji font.
                if (k.kind == KeyKind.TAB) continue
                for (s in listOf(k.label, k.labelUpper, k.hint) + k.alts + k.alts.map(lang::upper)) out += s
            }
        }
        // Words the view draws itself: return key labels, the space bar, the emoji search bar, the language names.
        out += listOf("return", "go", "search", "send", "next", "done", "space", "Search", "Search Emoji")
        out += Languages.all.map { it.label }
        return out
    }

    @Test fun everyKeyLabelAlternateAndShiftedFormHasAGlyph() {
        val have = codePoints()
        val missing = drawnText().flatMap { it.codePoints().toArray().toList() }.filter { it >= 0x20 && it !in have }.toSortedSet()
        assertTrue("code points missing from Inter.ttf: ${missing.map { "U+%04X".format(it) }}", missing.isEmpty())
    }

    @Test fun keepsTheWeightAxisThatFontsKtAsksFor() {
        val fvar = tables.getValue("fvar")
        val first = fvar + u16(fvar + 4)
        val axisCount = u16(fvar + 8)
        val size = u16(fvar + 10)
        val axes = (0 until axisCount).associate { i ->
            val at = first + size * i
            String(ByteArray(4) { bytes.get(at + it) }, Charsets.US_ASCII) to
                Triple(bytes.getInt(at + 4) / 65536f, bytes.getInt(at + 8) / 65536f, bytes.getInt(at + 12) / 65536f)
        }
        val (min, default, max) = axes.getValue("wght")
        assertEquals(400f, default, 0f)
        assertTrue("weights 370 and 400 must be inside $min..$max", min <= 370f && max >= 400f)
        assertTrue("gvar (the glyph variations) is missing", "gvar" in tables)
    }

    @Test fun staysSmall() {
        assertTrue("Inter.ttf grew to ${bytes.capacity()} bytes", bytes.capacity() < 250_000)
    }
}
