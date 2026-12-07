package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.NextWords
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/** The real shipped data files, loaded once for every test class. */
object Assets {
    private val dir = File("src/main/assets/dict")
    val dict: Dictionary = Dictionary.load(File(dir, "en_US.bin").inputStream())
    val whitelist: Map<String, String> = File(dir, "en_US.whitelist.tsv").readLines()
        .map { it.split('\t') }.filter { it.size == 2 }.associate { it[0] to it[1] }
    val next: NextWords = NextWords.load(File(dir, "en_US.next.bin").inputStream(), dict.crc)
        ?: error("en_US.next.bin does not match en_US.bin: rerun tools/build_next.py")
}

/** WCAG 2.x contrast of ARGB colours, as the theme tests and the chip test measure it. */
object Contrast {
    private fun channel(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
    private fun luminance(c: Int) = 0.2126 * channel(c shr 16 and 255) + 0.7152 * channel(c shr 8 and 255) + 0.0722 * channel(c and 255)
    fun ratio(a: Int, b: Int) = (maxOf(luminance(a), luminance(b)) + 0.05) / (minOf(luminance(a), luminance(b)) + 0.05)
    /** [fg] drawn at [alpha] over a solid [bg]. */
    fun over(fg: Int, alpha: Int, bg: Int): Int = listOf(16, 8, 0).fold(0) { acc, s ->
        acc or (Math.round((fg shr s and 255) * alpha / 255.0 + (bg shr s and 255) * (1 - alpha / 255.0)).toInt() shl s)
    }
}

/** A phone-sized QWERTY (390 units wide, 33 wide keys on a 39 pitch) and finger paths drawn over it. */
object Qwerty {
    private const val PITCH = 39f
    private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val INDENT = floatArrayOf(0.5f, 1f, 2f)

    val geometry = GlideGeometry().also { g ->
        for ((r, row) in ROWS.withIndex()) for ((i, c) in row.withIndex()) {
            g.cx[c - 'a'] = (i + INDENT[r]) * PITCH
            g.cy[c - 'a'] = 21f + r * 54f
        }
        g.keyW = 33f
        g.keyH = 42f
        g.valid = true
    }

    /** The key centres a word passes through, a double letter counting once (the finger does not stop on it). */
    fun centres(word: String): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        var prev = ' '
        for (ch in word.lowercase()) {
            if (ch == prev) continue
            prev = ch
            out += geometry.cx[ch - 'a'] to geometry.cy[ch - 'a']
        }
        return out
    }

    class Path(val xs: FloatArray, val ys: FloatArray) { val n get() = xs.size }

    /** A clean straight-line path through the word's key centres. */
    fun clean(word: String): Path = sampled(centres(word), null, 0f, 0f, 0f)

    /**
     * A sloppy path: [noise] is the random wobble of every touch point and [offset] how far the first and last touch
     * land from their key centres, both in key widths; [cut] (0..1) rounds the corners the way a quick finger does.
     */
    fun sloppy(word: String, rnd: Random, noise: Float, offset: Float, cut: Float): Path =
        sampled(centres(word), rnd, noise, offset, cut)

    private fun sampled(pts: List<Pair<Float, Float>>, rnd: Random?, noise: Float, offset: Float, cut: Float): Path {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val step = 6f // a touch point about every 6 units, like a finger at normal speed
        for (i in 0 until pts.size - 1) {
            val (x0, y0) = pts[i]
            val (x1, y1) = pts[i + 1]
            val len = Math.hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat()
            val k = maxOf(1, (len / step).toInt())
            for (j in 0 until k) { xs += x0 + (x1 - x0) * j / k; ys += y0 + (y1 - y0) * j / k }
        }
        xs += pts.last().first; ys += pts.last().second
        val px = xs.toFloatArray()
        val py = ys.toFloatArray()
        if (cut > 0f) for (pass in 0 until 3) for (i in 1 until px.size - 1) {
            px[i] += cut * ((px[i - 1] + px[i + 1]) / 2f - px[i])
            py[i] += cut * ((py[i - 1] + py[i + 1]) / 2f - py[i])
        }
        if (rnd != null) {
            val w = geometry.keyW
            // A finger drifts off the ideal line slowly (about two keys per wander), it does not jump about from one
            // touch point to the next. Add that drift plus a little digitiser jitter.
            val keep = 0.92f
            val fresh = noise * w * Math.sqrt(1.0 - keep * keep).toFloat()
            var dx = rnd.nextGaussian().toFloat() * noise * w
            var dy = rnd.nextGaussian().toFloat() * noise * w
            for (i in px.indices) {
                dx = keep * dx + fresh * rnd.nextGaussian().toFloat()
                dy = keep * dy + fresh * rnd.nextGaussian().toFloat()
                px[i] += dx + rnd.nextGaussian().toFloat() * 1.5f
                py[i] += dy + rnd.nextGaussian().toFloat() * 1.5f
            }
            val a = rnd.nextFloat() * 2 * Math.PI.toFloat()
            px[0] += Math.cos(a.toDouble()).toFloat() * offset * w; py[0] += Math.sin(a.toDouble()).toFloat() * offset * w
            val b = rnd.nextFloat() * 2 * Math.PI.toFloat()
            px[px.size - 1] += Math.cos(b.toDouble()).toFloat() * offset * w; py[py.size - 1] += Math.sin(b.toDouble()).toFloat() * offset * w
        }
        return Path(px, py)
    }
}

/** Small word lists and keyboards for languages whose real data is not in the repo, built in memory. */
object Fixtures {
    /**
     * A word list in the shipped KBD1 layout (tools/build_dict.py): each word with its frequency, 0..255. A word
     * written with a capital is filed under its lowercase key and shown with the capital.
     */
    fun wordList(vararg words: Pair<String, Int>): Dictionary {
        class Entry(val key: ByteArray, val display: ByteArray?, val freq: Int)
        val entries = words.map { (w, f) ->
            val key = w.lowercase()
            Entry(key.toByteArray(Charsets.UTF_8), if (key == w) null else w.toByteArray(Charsets.UTF_8), f)
        }.sortedWith { a, b ->
            val n = minOf(a.key.size, b.key.size)
            (0 until n).map { (a.key[it].toInt() and 0xFF) - (b.key[it].toInt() and 0xFF) }.firstOrNull { it != 0 } ?: (a.key.size - b.key.size)
        }
        val blob = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        for (e in entries) {
            offsets += blob.size()
            blob.write(e.freq)
            blob.write(if (e.display != null) 2 else 0)
            blob.write(e.key.size)
            blob.write(e.key)
            if (e.display != null) { blob.write(e.display.size); blob.write(e.display) }
        }
        offsets += blob.size()
        val out = ByteBuffer.allocate(8 + offsets.size * 4 + blob.size()).order(ByteOrder.LITTLE_ENDIAN)
        out.put("KBD1".toByteArray(Charsets.US_ASCII)).putInt(entries.size)
        offsets.forEach { out.putInt(it) }
        out.put(blob.toByteArray())
        return Dictionary.load(out.array().inputStream())
    }

    /** The letter keys of [lang] as the view lays them out on a 1080 px wide phone, for glide typing. */
    fun geometry(lang: LanguageSpec): GlideGeometry {
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, lang = lang)
        Layouts.place(rows, 1080f, Metrics.portrait(3f))
        return GlideGeometry(lang.layout).also { Layouts.fillGlideGeometry(rows, it) }
    }

    /** A straight finger path through the keys of [word] on [g], a touch point about every 15 px. */
    fun path(word: String, g: GlideGeometry): Qwerty.Path {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val slots = word.map { g.layout.slotFolded(it.code) }.filter { it >= 0 }
        for (i in 0 until slots.size - 1) {
            val (a, b) = slots[i] to slots[i + 1]
            val steps = maxOf(1, (Math.hypot((g.cx[b] - g.cx[a]).toDouble(), (g.cy[b] - g.cy[a]).toDouble()) / 15).toInt())
            for (j in 0 until steps) { xs += g.cx[a] + (g.cx[b] - g.cx[a]) * j / steps; ys += g.cy[a] + (g.cy[b] - g.cy[a]) * j / steps }
        }
        xs += g.cx[slots.last()]; ys += g.cy[slots.last()]
        return Qwerty.Path(xs.toFloatArray(), ys.toFloatArray())
    }
}
