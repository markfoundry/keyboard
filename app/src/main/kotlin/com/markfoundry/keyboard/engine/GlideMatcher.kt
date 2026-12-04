package com.markfoundry.keyboard.engine

import kotlin.math.sqrt

/** Centres of the 26 letter keys and the size of one key, in the same units as the touch path. */
class GlideGeometry {
    val cx = FloatArray(26)
    val cy = FloatArray(26)
    var keyW = 1f
    var keyH = 1f
    var valid = false

    fun copyFrom(o: GlideGeometry) {
        o.cx.copyInto(cx); o.cy.copyInto(cy)
        keyW = o.keyW; keyH = o.keyH; valid = o.valid
    }
}

/**
 * Turns the path of a finger across the letter keys into words.
 *
 * Each candidate word is drawn as the line through its letters' key centres. The finger path and that line are both
 * resampled to the same number of points and compared point by point, so only the way the finger moved over the keys
 * matters, not how fast. Candidates are pruned first (the word must start near where the finger went down and end near
 * where it lifted, and its line must be about as long as the path), then ranked by distance minus a bonus for common
 * words and for words that commonly follow the previous one.
 */
class GlideMatcher(private val dict: Dictionary, private val next: NextWords?) {

    fun match(
        xs: FloatArray, ys: FloatArray, n: Int, g: GlideGeometry, prev: String? = null, limit: Int = 3,
    ): List<String> {
        if (n < 2 || !g.valid) return emptyList()
        val len = length(xs, ys, n)
        if (len < MIN_LENGTH_KEYS * g.keyW) return emptyList()

        val user = FloatArray(2 * SAMPLES)
        resample(xs, ys, n, len, user)
        val starts = nearLetters(xs[0], ys[0], g, FIRST_RADIUS)
        val ends = nearLetters(xs[n - 1], ys[n - 1], g, LAST_RADIUS)
        val follow = followers(prev)

        val topIdx = IntArray(limit)
        val topCost = FloatArray(limit)
        var top = 0
        val lx = FloatArray(MAX_LETTERS)
        val ly = FloatArray(MAX_LETTERS)
        val tmpl = FloatArray(2 * SAMPLES)

        for (c in 0 until 26) {
            if (!starts[c]) continue
            for (i in dict.firstLetterRange('a' + c)) {
                val kl = dict.keyLen(i)
                if (kl < 2 || kl > MAX_LETTERS) continue
                val last = dict.keyByte(i, kl - 1) - 'a'.code
                if (last < 0 || last > 25 || !ends[last] || dict.isOffensive(i)) continue

                var m = 0
                var prevLetter = -1
                var ok = true
                for (k in 0 until kl) {
                    val l = dict.keyByte(i, k) - 'a'.code
                    if (l < 0 || l > 25) { ok = false; break }
                    if (l != prevLetter) { lx[m] = g.cx[l]; ly[m] = g.cy[l]; m++; prevLetter = l }
                }
                if (!ok || m < 2) continue
                val tl = length(lx, ly, m)
                if (tl < len * MIN_RATIO || tl > len * MAX_RATIO) continue

                resample(lx, ly, m, tl, tmpl)
                val bound = if (top == limit) (topCost[top - 1] + FREQ_WEIGHT + CONTEXT_WEIGHT) * g.keyW * SAMPLES else Float.MAX_VALUE
                val sum = distanceSum(user, tmpl, bound)
                if (sum >= bound) continue
                // Where the finger went down and lifted is the most certain part of the path, so it counts extra.
                val ends = dist(user[0] - tmpl[0], user[1] - tmpl[1]) + dist(user[2 * SAMPLES - 2] - tmpl[2 * SAMPLES - 2], user[2 * SAMPLES - 1] - tmpl[2 * SAMPLES - 1])
                var cost = sum / (SAMPLES * g.keyW) + END_WEIGHT * ends / g.keyW - FREQ_WEIGHT * dict.freq(i) / 255f
                if (follow.contains(i)) cost -= CONTEXT_WEIGHT

                if (top < limit || cost < topCost[top - 1]) {
                    var pos = if (top < limit) top else top - 1
                    while (pos > 0 && topCost[pos - 1] > cost) { topCost[pos] = topCost[pos - 1]; topIdx[pos] = topIdx[pos - 1]; pos-- }
                    topCost[pos] = cost; topIdx[pos] = i
                    if (top < limit) top++
                }
            }
        }
        return List(top) { dict.display(topIdx[it]) }
    }

    private fun followers(prev: String?): IntArray {
        if (prev == null || next == null) return NO_IDS
        val id = dict.indexOf(prev)
        return if (id < 0) NO_IDS else next.follow(id)
    }

    /** Letters whose key centre is within [radiusKeys] key widths of the point, and always the nearest one. */
    private fun nearLetters(x: Float, y: Float, g: GlideGeometry, radiusKeys: Float): BooleanArray {
        val out = BooleanArray(26)
        val r2 = (radiusKeys * g.keyW) * (radiusKeys * g.keyW)
        var best = 0
        var bestD = Float.MAX_VALUE
        for (l in 0 until 26) {
            val dx = g.cx[l] - x
            val dy = g.cy[l] - y
            val d = dx * dx + dy * dy
            if (d <= r2) out[l] = true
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

    /** [SAMPLES] points spaced evenly along the path's length. */
    private fun resample(xs: FloatArray, ys: FloatArray, n: Int, total: Float, out: FloatArray) {
        var seg = 0
        var segStart = 0f
        var segLen = dist(xs[1] - xs[0], ys[1] - ys[0])
        for (k in 0 until SAMPLES) {
            val target = total * k / (SAMPLES - 1)
            while (seg < n - 2 && target > segStart + segLen) {
                segStart += segLen
                seg++
                segLen = dist(xs[seg + 1] - xs[seg], ys[seg + 1] - ys[seg])
            }
            val t = if (segLen <= 0f) 0f else ((target - segStart) / segLen).coerceIn(0f, 1f)
            out[2 * k] = xs[seg] + (xs[seg + 1] - xs[seg]) * t
            out[2 * k + 1] = ys[seg] + (ys[seg + 1] - ys[seg]) * t
        }
    }

    /** Sum of point-to-point distances, or Float.MAX_VALUE as soon as it passes [bound]. */
    private fun distanceSum(a: FloatArray, b: FloatArray, bound: Float): Float {
        var sum = 0f
        for (k in 0 until SAMPLES) {
            sum += dist(a[2 * k] - b[2 * k], a[2 * k + 1] - b[2 * k + 1])
            if (sum > bound) return Float.MAX_VALUE
        }
        return sum
    }

    private fun dist(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)

    private companion object {
        val NO_IDS = IntArray(0)
        const val SAMPLES = 40
        const val MAX_LETTERS = 24
        const val MIN_LENGTH_KEYS = 1.3f
        const val MIN_RATIO = 0.55f
        const val MAX_RATIO = 1.9f
        const val FIRST_RADIUS = 1.4f
        const val LAST_RADIUS = 1.7f
        const val FREQ_WEIGHT = 0.8f
        const val END_WEIGHT = 0.25f
        const val CONTEXT_WEIGHT = 0.25f
    }
}
