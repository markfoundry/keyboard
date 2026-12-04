package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.NextWords
import java.io.File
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
