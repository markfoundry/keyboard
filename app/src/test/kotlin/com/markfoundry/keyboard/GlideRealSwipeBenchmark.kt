package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.GlideTuning
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import java.io.File
import java.util.zip.CRC32
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Glide accuracy on swipes drawn by real people (the "How We Swipe" dataset), placed on this app's own letter page.
 *
 * Opt-in, because the data is not in the repo: build the trace file with tools/glide_dataset.py and point
 * GLIDE_DATASET (or -Dglide.dataset) at it. Without it every test here is skipped.
 *
 * Users are split in two by a hash of their id. Constants are tuned on the first half only; the numbers to quote are
 * the ones from the second, held-out half. The site that collected the swipes only kept a swipe that started and ended
 * within 1.25 keys of the right letters, so the very worst swipes are missing: real use is a little harder than this.
 */
class GlideRealSwipeBenchmark {
    private class Trace(val word: String, val prev: String?, val xs: FloatArray, val ys: FloatArray)

    private class Data(val tuning: List<Trace>, val heldOut: List<Trace>, val skipped: String)

    private class Score(val n: Int, val top1: Int, val top3: Int) {
        override fun toString() = "top1=%.1f%% top3=%.1f%% (n=%d)".format(100.0 * top1 / n, 100.0 * top3 / n, n)
    }

    private val dict = Assets.dict

    /** The letter page exactly as KeyboardView lays it out on a 1080 px wide phone at density 3. */
    private val metrics = Metrics.portrait(3f)
    private val width = 1080f
    private val geo = GlideGeometry().also { g ->
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false)
        Layouts.place(rows, width, metrics)
        Layouts.fillGlideGeometry(rows, g)
        check(g.valid)
    }

    private fun datasetFile(): File? {
        val path = System.getProperty("glide.dataset") ?: System.getenv("GLIDE_DATASET") ?: return null
        return File(path).takeIf { it.isFile }
    }

    /**
     * Reads the traces and moves them from the dataset's keyboard (ten keys wide, letter rows 1/3.7 of its height)
     * onto this app's keys: a point that was some fraction of a key off a key centre there is the same fraction off
     * the same key here.
     */
    private fun load(file: File): Data {
        val pitch = (width - 2 * metrics.margin + metrics.hGap) / 10f
        val left = metrics.margin - metrics.hGap / 2f
        val rowPitch = metrics.keyH + metrics.vGap
        val firstRow = metrics.barH + metrics.topPad + metrics.keyH / 2f
        val tuning = ArrayList<Trace>()
        val heldOut = ArrayList<Trace>()
        var notInDict = 0
        var offensive = 0
        var tooShort = 0
        file.forEachLine { line ->
            val f = line.split('\t')
            if (f.size != 4) return@forEachLine
            val word = f[1]
            val id = dict.indexOf(word)
            when {
                word.length < 2 -> { tooShort++; return@forEachLine }
                id < 0 -> { notInDict++; return@forEachLine }
                dict.isOffensive(id) -> { offensive++; return@forEachLine }
            }
            val c = f[3].split(',')
            val n = c.size / 2
            val xs = FloatArray(n) { left + c[2 * it].toFloat() * 10f * pitch }
            val ys = FloatArray(n) { firstRow + (c[2 * it + 1].toFloat() * 3.7f - 0.5f) * rowPitch }
            val crc = CRC32().also { it.update(f[0].toByteArray()) }.value
            (if (crc % 2 == 0L) tuning else heldOut) += Trace(word, f[2].takeIf { it != "-" }, xs, ys)
        }
        val skipped = "skipped: $notInDict not in the dictionary, $tooShort one-letter words, $offensive offensive"
        return Data(tuning, heldOut, skipped)
    }

    private fun score(matcher: GlideMatcher, traces: List<Trace>, context: Boolean): Score {
        var top1 = 0
        var top3 = 0
        for (t in traces) {
            val r = matcher.match(t.xs, t.ys, t.xs.size, geo, if (context) t.prev else null)
            if (r.isNotEmpty() && r[0].lowercase() == t.word) top1++
            if (r.any { it.lowercase() == t.word }) top3++
        }
        return Score(traces.size, top1, top3)
    }

    @Test fun accuracyOnRealSwipes() {
        val file = datasetFile()
        assumeTrue("no swipe dataset: set GLIDE_DATASET to run this", file != null)
        val data = load(file!!)
        val matcher = GlideMatcher(dict, Assets.next)
        println("real swipes: ${data.tuning.size} tuning, ${data.heldOut.size} held out; ${data.skipped}")
        println("real swipes tuning split, with previous word: ${score(matcher, data.tuning, true)}")
        println("real swipes HELD OUT, with previous word:     ${score(matcher, data.heldOut, true)}")
        println("real swipes HELD OUT, no previous word:       ${score(matcher, data.heldOut, false)}")
        val t0 = System.nanoTime()
        for (t in data.heldOut.take(2000)) matcher.match(t.xs, t.ys, t.xs.size, geo, t.prev)
        println("real swipes: %.2f ms per match".format((System.nanoTime() - t0) / 1e6 / minOf(2000, data.heldOut.size)))
    }

    private class Knob(val name: String, val step: Float, val get: (GlideTuning) -> Float, val set: (GlideTuning, Float) -> Unit)

    /**
     * Retunes the matcher's constants on the tuning split only (set GLIDE_TUNE=1 as well): each constant in turn is
     * nudged up and down and the nudge is kept if top-1 plus top-3 goes up. Prints the constants to copy into
     * GlideTuning; the held-out numbers are printed only for the final set.
     */
    @Test fun tuneOnTheTuningSplit() {
        val file = datasetFile()
        assumeTrue("set GLIDE_DATASET and GLIDE_TUNE to run this", file != null && System.getenv("GLIDE_TUNE") != null)
        val data = load(file!!)
        val sample = data.tuning.filterIndexed { i, _ -> i % 3 == 0 }
        val knobs = listOf(
            Knob("cornerWeight", 0.15f, { it.cornerWeight }, { t, v -> t.cornerWeight = v }),
            Knob("cornerPow", 0.15f, { it.cornerPow }, { t, v -> t.cornerPow = v }),
            Knob("dirWeight", 0.1f, { it.dirWeight }, { t, v -> t.dirWeight = v }),
            Knob("startWeight", 0.1f, { it.startWeight }, { t, v -> t.startWeight = v }),
            Knob("endWeight", 0.1f, { it.endWeight }, { t, v -> t.endWeight = v }),
            Knob("freqWeight", 0.1f, { it.freqWeight }, { t, v -> t.freqWeight = v }),
            Knob("contextWeight", 0.05f, { it.contextWeight }, { t, v -> t.contextWeight = v }),
            Knob("firstRadius", 0.2f, { it.firstRadius }, { t, v -> t.firstRadius = v }),
            Knob("lastRadius", 0.2f, { it.lastRadius }, { t, v -> t.lastRadius = v }),
            Knob("minRatio", 0.05f, { it.minRatio }, { t, v -> t.minRatio = v }),
            Knob("maxRatio", 0.2f, { it.maxRatio }, { t, v -> t.maxRatio = v }),
        )
        val tuning = GlideTuning()
        val matcher = GlideMatcher(dict, Assets.next, tuning)
        fun value(): Int = score(matcher, sample, true).let { it.top1 + it.top3 }
        var best = value()
        println("tune start: $best of ${2 * sample.size}")
        for (round in 1..4) {
            var improved = false
            for (k in knobs) {
                for (dir in floatArrayOf(1f, -1f)) {
                    while (true) {
                        val old = k.get(tuning)
                        val v = old + dir * k.step
                        if (v < 0f) break
                        k.set(tuning, v)
                        val got = value()
                        if (got > best) { best = got; improved = true } else { k.set(tuning, old); break }
                    }
                }
            }
            println("tune round $round: $best  " + knobs.joinToString { "${it.name}=%.2f".format(it.get(tuning)) })
            if (!improved) break
        }
        println("tuned, tuning split: ${score(matcher, data.tuning, true)}")
        println("tuned, HELD OUT:     ${score(matcher, data.heldOut, true)}")
    }
}
