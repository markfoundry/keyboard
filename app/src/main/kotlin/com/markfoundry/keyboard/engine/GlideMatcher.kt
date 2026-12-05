package com.markfoundry.keyboard.engine

import kotlin.math.sqrt

/**
 * Centres of the letter keys of [layout], by [LetterLayout.slot] (a-z are 0..25), and the size of one key, in the same
 * units as the touch path.
 */
class GlideGeometry(val layout: LetterLayout = LetterLayout.QWERTY) {
    val cx = FloatArray(layout.slotCount)
    val cy = FloatArray(layout.slotCount)
    var keyW = 1f
    var keyH = 1f
    var valid = false

    fun copy(): GlideGeometry = GlideGeometry(layout).also { g ->
        cx.copyInto(g.cx); cy.copyInto(g.cy)
        g.keyW = keyW; g.keyH = keyH; g.valid = valid
    }
}

/** The constants of [GlideMatcher]. Variable only so the real-swipe benchmark can retune them; the app uses the defaults. */
internal class GlideTuning {
    /** Points the finger path is resampled to. */
    var samples = 48
    /** Cost of passing a letter of the word at a distance, per key width, and how it shrinks with the word's length. */
    var cornerWeight = 0.25f
    var cornerPow = 0.65f
    /** Cost of moving against the line between two letters: 0 along it, 2 * this straight back. */
    var dirWeight = 1.7f
    var startWeight = 0.45f
    var endWeight = 0.25f
    var freqWeight = 1.3f
    var contextWeight = 0.35f
    var firstRadius = 2f
    var lastRadius = 3.3f
    var minRatio = 0.3f
    var maxRatio = 1.5f
}

/**
 * Turns the path of a finger across the letter keys into words.
 *
 * Each candidate word is the line through its letters' key centres (a doubled letter counts once). The finger path is
 * resampled to evenly spaced points, and every point is given to one stretch of that line, in order: the points start
 * on the first stretch, may only move on to the next one, and end on the last letter. A point costs its distance from
 * its stretch, and moving on to the next stretch costs the distance to the letter between the two, so the finger has
 * to pass near every letter of the word in order and may not wander where the word has no letters. Only the way the
 * finger moved over the keys matters, not how fast. The best assignment is found by dynamic programming over tables
 * filled once per path, so a candidate costs a few hundred additions.
 *
 * Candidates are the dictionary's words, read without their apostrophes ("dont" finds "don't"), and the user's learned
 * words when a [UserWords] is given. In a language that writes accents ([accents]) a letter without a key of its own
 * counts as the key it is held on ("cafe" finds "café"); elsewhere a word with such a letter cannot be glided, so in
 * English "fiance" is never pushed aside by "fiancé". They are pruned first (the word must start near where the finger went down and end
 * near where it lifted, its
 * line must be about as long as the path, and its letters must all be near the path), then ranked by that cost minus a
 * bonus for common words and for words that commonly follow the previous one.
 */
class GlideMatcher internal constructor(
    private val dict: Dictionary, private val next: NextWords?, private val t: GlideTuning, private val user: UserWords? = null,
    private val accents: Boolean = false,
) {
    /** [user]: the user's learned words are candidates too, ranked like fairly common words. */
    constructor(dict: Dictionary, next: NextWords?, user: UserWords? = null, accents: Boolean = false) :
        this(dict, next, GlideTuning(), user, accents)

    /** The key a letter is glided on, or -1: its own, or with [accents] the one it is held on. */
    private fun keyOf(code: Int): Int = if (accents) layout.slotFolded(code) else layout.slotOwn(code)

    /** A learned word as a candidate: its letters as bytes and a frequency on the dictionary's 0..255 scale. */
    private class Learned(val word: String, val bytes: ByteArray, val freq: Int)

    private var learned: List<Learned> = emptyList()
    private var learnedVersion = -1

    // Scratch space, reused by every call (match is synchronized).
    private var px = FloatArray(0)          // the finger path, in key widths
    private var py = FloatArray(0)
    private var ux = FloatArray(0)          // the path resampled
    private var uy = FloatArray(0)
    private var dx = FloatArray(0)          // unit direction of travel at each sample (0,0 where it stands still)
    private var dy = FloatArray(0)
    private var letterDist = FloatArray(0)  // [letter * samples + j]: sample j to that key centre
    private var segCost = FloatArray(0)     // [(a * keys + b) * samples + j]: sample j to the stretch a -> b
    private var segStamp = IntArray(0)
    private var stamp = 0
    private var keys = 0                    // letter keys (slots) of the layout being glided on
    private var layout = LetterLayout.QWERTY
    private var kx = FloatArray(0)          // key centres in key widths
    private var ky = FloatArray(0)
    private var minDist = FloatArray(0)     // how close the path ever gets to each key
    private val letters = IntArray(MAX_LETTERS)
    private val cost = FloatArray(MAX_LETTERS)
    // Per call: the best candidates so far, where the path ends, how long a word's line may be, the learned words.
    private var topIdx = IntArray(0)        // dictionary ids, or -1 - index into [mine]
    private var topCost = FloatArray(0)
    private var top = 0
    private var starts = BooleanArray(0)
    private var ends = BooleanArray(0)
    private var minLen = 0f
    private var maxLen = 0f
    private var mine: List<Learned> = emptyList()

    @Synchronized
    fun match(
        xs: FloatArray, ys: FloatArray, n: Int, g: GlideGeometry, prev: String? = null, limit: Int = 3,
    ): List<String> {
        if (n < 2 || !g.valid || limit <= 0) return emptyList()
        val s = t.samples
        val inv = 1f / g.keyW

        // The path in key widths, so every distance below is in keys.
        if (px.size < n) { px = FloatArray(n); py = FloatArray(n) }
        for (k in 0 until n) { px[k] = xs[k] * inv; py[k] = ys[k] * inv }
        val len = length(px, py, n)
        if (len < MIN_LENGTH_KEYS) return emptyList()

        val nk = g.layout.slotCount
        layout = g.layout
        if (ux.size != s || keys != nk) {
            keys = nk
            ux = FloatArray(s); uy = FloatArray(s); dx = FloatArray(s); dy = FloatArray(s)
            letterDist = FloatArray(nk * s); segCost = FloatArray(nk * nk * s)
            segStamp = IntArray(nk * nk); stamp = 0
            kx = FloatArray(nk); ky = FloatArray(nk); minDist = FloatArray(nk)
        }
        resample(px, py, n, len, ux, uy, s)
        for (j in 0 until s) {
            val a = if (j > 0) j - 1 else 0
            val b = if (j < s - 1) j + 1 else s - 1
            val ddx = ux[b] - ux[a]
            val ddy = uy[b] - uy[a]
            val d = dist(ddx, ddy)
            if (d > 1e-4f) { dx[j] = ddx / d; dy[j] = ddy / d } else { dx[j] = 0f; dy[j] = 0f }
        }
        for (l in 0 until nk) {
            kx[l] = g.cx[l] * inv; ky[l] = g.cy[l] * inv
            var best = Float.MAX_VALUE
            val base = l * s
            for (j in 0 until s) {
                val d = dist(ux[j] - kx[l], uy[j] - ky[l])
                letterDist[base + j] = d
                if (d < best) best = d
            }
            minDist[l] = best
        }
        if (++stamp == Int.MAX_VALUE) { stamp = 1; segStamp.fill(0) }

        starts = nearLetters(ux[0], uy[0], t.firstRadius)
        ends = nearLetters(ux[s - 1], uy[s - 1], t.lastRadius)
        val follow = followers(prev)
        minLen = len * t.minRatio
        maxLen = len * t.maxRatio
        if (topIdx.size != limit) { topIdx = IntArray(limit); topCost = FloatArray(limit) }
        top = 0
        mine = learnedWords()

        for (c in 0 until 26) {
            if (!starts[c]) continue
            for (i in dict.firstLetterRange('a' + c)) {
                if (!dict.isOffensive(i)) consider(i, dict.keyLen(i), dict.freq(i), follow.contains(i), s)
            }
        }
        // Words that begin with an accented letter are filed after "z"; each is checked against its own first key.
        for (i in dict.nonAsciiRange()) {
            if (!dict.isOffensive(i)) consider(i, dict.keyLen(i), dict.freq(i), follow.contains(i), s)
        }
        for (k in mine.indices) consider(-1 - k, mine[k].bytes.size, mine[k].freq, false, s)
        return List(top) { val id = topIdx[it]; if (id >= 0) dict.display(id) else mine[-1 - id].word }
    }

    /** One byte of candidate [id]'s key: a dictionary word, or (when negative) a learned word. */
    private fun byteAt(id: Int, k: Int): Int = if (id >= 0) dict.keyByte(id, k) else mine[-1 - id].bytes[k].toInt() and 0xFF

    /**
     * Scores candidate [id] of [kl] key bytes and keeps it if it is among the best. Apostrophes are skipped, so "dont"
     * glides to "don't"; any other character that is not a letter with a key rules the word out.
     */
    private fun consider(id: Int, kl: Int, freq: Int, inContext: Boolean, s: Int) {
        if (kl < 2 || kl > MAX_LETTERS) return
        var end = kl - 1
        while (end > 0 && byteAt(id, end) == APOSTROPHE) end--
        // Most words end in a plain letter, which settles it without reading the rest.
        val lastByte = byteAt(id, end)
        if (lastByte < 0x80) {
            val last = keyOf(lastByte)
            if (last < 0 || !ends[last]) return
        }

        // The word's letters (doubles once), the length of its line, and how far the path stays from them.
        var w = 0
        var prevLetter = -1
        var tl = 0f
        var far = 0f
        var k = 0
        while (k < kl) {
            var b = byteAt(id, k++)
            if (b == APOSTROPHE) continue
            if (b >= 0x80) {
                // Two UTF-8 bytes hold every letter the keyboard types; anything longer is not one.
                if (b < 0xC2 || b > 0xDF || k >= kl) return
                b = ((b and 0x1F) shl 6) or (byteAt(id, k++) and 0x3F)
            }
            val l = keyOf(b)
            if (l < 0) return
            if (w == 0 && !starts[l]) return
            if (l == prevLetter) continue
            if (w > 0) { tl += dist(kx[l] - kx[prevLetter], ky[l] - ky[prevLetter]); far += minDist[l] }
            letters[w++] = l
            prevLetter = l
        }
        if (w < 2 || !ends[prevLetter] || tl < minLen || tl > maxLen) return
        far -= minDist[prevLetter] // the last letter is paid for by the end weight, not as a corner

        var prior = -t.freqWeight / 255f * freq
        if (inContext) prior -= t.contextWeight
        val cornerScale = if (w > 2) t.cornerWeight / Math.pow((w - 2).toDouble(), t.cornerPow.toDouble()).toFloat() else 0f
        val fixed = prior + t.startWeight * letterDist[letters[0] * s] + t.endWeight * letterDist[prevLetter * s + s - 1]
        val limit = topIdx.size
        val worst = if (top == limit) topCost[top - 1] else Float.MAX_VALUE
        if (fixed + cornerScale * far >= worst) return

        val shape = align(w, s, cornerScale, worst - fixed)
        val total = fixed + shape
        if (total >= worst) return
        var pos = if (top < limit) top else top - 1
        while (pos > 0 && topCost[pos - 1] > total) { topCost[pos] = topCost[pos - 1]; topIdx[pos] = topIdx[pos - 1]; pos-- }
        topCost[pos] = total; topIdx[pos] = id
        if (top < limit) top++
    }

    /** The user's known words that the dictionary lacks, rebuilt only when they changed. */
    private fun learnedWords(): List<Learned> {
        val u = user ?: return emptyList()
        val v = u.version
        if (v != learnedVersion) {
            learned = u.known().filter { (w, _) -> dict.indexOf(w) < 0 }
                .map { (w, n) -> Learned(w, w.toByteArray(Charsets.UTF_8), minOf(MAX_FREQ, LEARNED_FREQ + minOf(n, 20))) }
            learnedVersion = v
        }
        return learned
    }

    /**
     * The cheapest way to hand the samples, in order, to the [w] stretches of the word in [letters]: the mean distance
     * of a sample from its stretch plus [cornerScale] times the distance to each inner letter at the sample where the
     * path moves past it. Gives up (Float.MAX_VALUE) once every way costs more than [budget].
     */
    private fun align(w: Int, s: Int, cornerScale: Float, budget: Float): Float {
        val perSample = 1f / s
        val lastBase = letters[w - 1] * s
        val limit = if (budget >= Float.MAX_VALUE / 2) Float.MAX_VALUE else budget
        for (k in 0 until w - 1) segment(letters[k], letters[k + 1], s)
        cost[0] = segCost[(letters[0] * keys + letters[1]) * s] * perSample
        for (k in 1 until w) cost[k] = Float.MAX_VALUE
        for (j in 1 until s) {
            var low = Float.MAX_VALUE
            for (k in w - 1 downTo 0) {
                var best = cost[k]
                if (k > 0 && cost[k - 1] < Float.MAX_VALUE) {
                    // Moving on from the stretch before: pay for how far this sample is from the letter between them.
                    val moved = cost[k - 1] + (if (k < w - 1) cornerScale * letterDist[letters[k] * s + j] else 0f)
                    if (moved < best) best = moved
                }
                if (best < Float.MAX_VALUE) {
                    best += perSample * (if (k < w - 1) segCost[(letters[k] * keys + letters[k + 1]) * s + j] else letterDist[lastBase + j])
                    if (best < low) low = best
                }
                cost[k] = best
            }
            if (low >= limit) return Float.MAX_VALUE
        }
        return cost[w - 1]
    }

    /** Fills the cost of every sample against the stretch from key [a] to key [b], once per path. */
    private fun segment(a: Int, b: Int, s: Int) {
        val pair = a * keys + b
        if (segStamp[pair] == stamp) return
        segStamp[pair] = stamp
        val ax = kx[a]
        val ay = ky[a]
        val vx = kx[b] - ax
        val vy = ky[b] - ay
        val vv = vx * vx + vy * vy
        val vl = sqrt(vv)
        val dirWeight = t.dirWeight
        val base = pair * s
        for (j in 0 until s) {
            val wx = ux[j] - ax
            val wy = uy[j] - ay
            val f = ((wx * vx + wy * vy) / vv).coerceIn(0f, 1f)
            var c = dist(wx - f * vx, wy - f * vy)
            if (dirWeight > 0f) c += dirWeight * (1f - (dx[j] * vx + dy[j] * vy) / vl) * (if (dx[j] == 0f && dy[j] == 0f) 0f else 1f)
            segCost[base + j] = c
        }
    }

    private fun followers(prev: String?): IntArray {
        if (prev == null || next == null) return NO_IDS
        val id = dict.indexOf(prev)
        return if (id < 0) NO_IDS else next.follow(id)
    }

    /** Letters whose key centre is within [radius] key widths of the point, and always the nearest one. */
    private fun nearLetters(x: Float, y: Float, radius: Float): BooleanArray {
        val out = BooleanArray(keys)
        var best = 0
        var bestD = Float.MAX_VALUE
        for (l in 0 until keys) {
            val d = dist(kx[l] - x, ky[l] - y)
            if (d <= radius) out[l] = true
            if (d < bestD) { bestD = d; best = l }
        }
        out[best] = true
        return out
    }

    private fun length(xs: FloatArray, ys: FloatArray, n: Int): Float {
        var total = 0f
        for (k in 1 until n) total += dist(xs[k] - xs[k - 1], ys[k] - ys[k - 1])
        return total
    }

    /** [count] points spaced evenly along the path's length. */
    private fun resample(xs: FloatArray, ys: FloatArray, n: Int, total: Float, ox: FloatArray, oy: FloatArray, count: Int) {
        var seg = 0
        var segStart = 0f
        var segLen = dist(xs[1] - xs[0], ys[1] - ys[0])
        for (k in 0 until count) {
            val target = total * k / (count - 1)
            while (seg < n - 2 && target > segStart + segLen) {
                segStart += segLen
                seg++
                segLen = dist(xs[seg + 1] - xs[seg], ys[seg + 1] - ys[seg])
            }
            val f = if (segLen <= 0f) 0f else ((target - segStart) / segLen).coerceIn(0f, 1f)
            ox[k] = xs[seg] + (xs[seg + 1] - xs[seg]) * f
            oy[k] = ys[seg] + (ys[seg + 1] - ys[seg]) * f
        }
    }

    private fun dist(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)

    private companion object {
        val NO_IDS = IntArray(0)
        const val MAX_LETTERS = 24
        const val MIN_LENGTH_KEYS = 1.3f
        const val APOSTROPHE = '\''.code
        const val MAX_FREQ = 255

        /** A learned word ranks like a dictionary word this common, plus its count (the Suggester does the same). */
        const val LEARNED_FREQ = 140
    }
}
