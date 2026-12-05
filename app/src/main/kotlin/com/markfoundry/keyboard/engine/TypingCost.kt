package com.markfoundry.keyboard.engine

/**
 * How unlikely it is that someone meaning one word typed another on the keys of [layout].
 *
 * Costs are in AOSP LatinIME's units and adapted from its ScoringParams (Apache-2.0, see NOTICE): a neighbouring key
 * is cheap, a doubled letter typed once fairly cheap, a letter hit twice, a swapped pair or a missing letter dearer,
 * a far-away or an extra letter dearest. On that scale the whole range of word frequency is worth [LANGUAGE_WEIGHT].
 *
 * LatinIME prices a near miss by how far the finger landed from the key it meant. A typed word has no touch points,
 * so this assumes every touch hit the centre of the key that was typed: a near miss then costs [PROXIMITY] plus
 * [DISTANCE_WEIGHT_LENGTH] times the squared distance between the two keys, in key widths.
 */
internal class TypingCost private constructor(private val layout: LetterLayout) {
    private val n = layout.slotCount
    private val sub = FloatArray(n * n)
    private val near = BooleanArray(n * n)

    init {
        for (a in 0 until n) for (b in 0 until n) {
            val dx = layout.x(a) - layout.x(b)
            val dy = layout.y(a) - layout.y(b)
            val d2 = dx * dx + dy * dy
            near[a * n + b] = a != b && d2 <= NEAR_SQUARED
            sub[a * n + b] = when {
                a == b -> 0f
                d2 <= NEAR_SQUARED -> PROXIMITY + DISTANCE_WEIGHT_LENGTH * d2
                a < 26 && b < 26 && ('a' + a) in VOWELS && ('a' + b) in VOWELS -> SUBSTITUTION
                else -> FAR_SUBSTITUTION
            }
        }
    }

    /** Typing [typed] when [meant] was meant: the cost of the letter actually hit. */
    fun substitution(typed: Char, meant: Char): Float {
        if (typed == meant) return 0f
        val a = layout.slot(typed)
        val b = layout.slot(meant)
        if (a in 0..25 && b in 0..25) return sub[a * n + b]
        // The same letter under another accent ("e" for "é", "i" for "ı") is the cheapest slip there is, also where
        // the accented letter has a key of its own: people leave accents to the keyboard.
        val ft = Letters.fold(typed)
        val fm = Letters.fold(meant)
        return when {
            ft == fm -> PROXIMITY
            a >= 0 && b >= 0 -> if (sub[a * n + b] > SUBSTITUTION && ft in VOWELS && fm in VOWELS) SUBSTITUTION else sub[a * n + b]
            else -> SUBSTITUTION
        }
    }

    private fun isNear(a: Char, b: Char): Boolean {
        val i = layout.slot(a)
        val j = layout.slot(b)
        return i >= 0 && j >= 0 && near[i * n + j]
    }

    /** The cheapest way to have typed [typed] while meaning [meant], both lowercase and shorter than [MAX_LEN]. */
    fun cost(typed: String, meant: String, s: Scratch): Float {
        val n = typed.length
        val m = meant.length
        val ins = s.ins
        val om = s.om
        for (i in 0 until n) ins[i] = insertion(typed, i)
        for (j in 0 until m) om[j] = omission(meant, j)
        val w = m + 1
        val d = s.cost
        d[0] = 0f
        for (j in 1..m) d[j] = d[j - 1] + om[j - 1]
        for (i in 1..n) {
            val row = i * w
            d[row] = d[row - w] + ins[i - 1]
            val t = typed[i - 1]
            for (j in 1..m) {
                var best = d[row - w + j - 1] + substitution(t, meant[j - 1])
                val extra = d[row - w + j] + ins[i - 1]
                if (extra < best) best = extra
                val missing = d[row + j - 1] + om[j - 1]
                if (missing < best) best = missing
                if (i > 1 && j > 1 && t == meant[j - 2] && typed[i - 2] == meant[j - 1] && t != typed[i - 2]) {
                    val swapped = d[row - 2 * w + j - 2] + TRANSPOSITION
                    if (swapped < best) best = swapped
                }
                d[row + j] = best
            }
        }
        val first = if (n > 0 && m > 0 && Letters.fold(typed[0]) != Letters.fold(meant[0])) FIRST_LETTER else 0f
        return d[n * w + m] + first
    }

    /** The user hit [typed][i] by mistake: dearer for a stray key than for a letter hit twice or a key brushed next to it. */
    private fun insertion(typed: String, i: Int): Float {
        val c = typed[i]
        val before = if (i > 0) typed[i - 1] else ' '
        val after = if (i + 1 < typed.length) typed[i + 1] else ' '
        return when {
            c == before || c == after -> INSERTION_SAME_CHAR
            isNear(c, before) || isNear(c, after) -> INSERTION_PROXIMITY_CHAR
            else -> INSERTION
        }
    }

    /** The user left out [meant][j]: free for an apostrophe, cheaper for the second of a double letter. */
    private fun omission(meant: String, j: Int): Float {
        val c = meant[j]
        return when {
            c == '\'' || c == '-' -> 0f
            j > 0 && meant[j - 1] == c -> OMISSION_SAME_CHAR
            else -> OMISSION
        }
    }

    /** Reusable work arrays; one per thread (a suggest() call), never shared. */
    class Scratch {
        val cost = FloatArray(MAX_LEN * MAX_LEN)
        val edits = IntArray(MAX_LEN * MAX_LEN)
        val ins = FloatArray(MAX_LEN)
        val om = FloatArray(MAX_LEN)
    }

    companion object {
        /** Longest word (plus one) the cost arrays are sized for. */
        const val MAX_LEN = 32

        // Adapted from AOSP LatinIME native/jni/src/suggest/policyimpl/typing/scoring_params.cpp (Apache-2.0), except
        // the three prices for doubled letters and swapped pairs (see below).
        const val PROXIMITY = 0.0694f
        const val DISTANCE_WEIGHT_LENGTH = 0.132f
        const val SUBSTITUTION = 0.3806f
        const val OMISSION = 0.467f
        const val OMISSION_SAME_CHAR = 0.30f
        const val INSERTION = 0.7248f
        const val INSERTION_SAME_CHAR = 0.42f
        const val INSERTION_PROXIMITY_CHAR = 0.674f
        const val TRANSPOSITION = 0.45f
        const val SPACE_OMISSION = 0.1f
        const val MULTI_WORD = 0.4182f
        const val LANGUAGE_WEIGHT = 1.1214f
        const val MAX_OUTPUT_SCORE_PER_INPUT = 0.1f

        /*
         * Three prices are not LatinIME's: a pair typed in the wrong order ([TRANSPOSITION], 0.5608 there), a letter
         * hit twice ([INSERTION_SAME_CHAR], 0.5508) and a double letter typed once ([OMISSION_SAME_CHAR], 0.345).
         * LatinIME has touch points to tell those slips from other words. On typed letters alone its prices lost to
         * two near misses ("thankss" read as "thanked", "freind" as "Freund"); these fix more of the sample and of
         * generated slips without changing more valid words (CorrectionsBenchmark).
         */

        /**
         * A letter nowhere near the one meant, other than one vowel for another. LatinIME charges [SUBSTITUTION], but with
         * real touch points it rarely has to; on typed letters alone that price made unrelated words win and corrected
         * many more valid words. Priced like a stray extra key it fixed more typos at the same over-correction rate.
         */
        const val FAR_SUBSTITUTION = INSERTION

        /** Extra cost when the first letter differs: people rarely get the first letter of a word wrong. */
        const val FIRST_LETTER = 0.2f

        private const val VOWELS = "aeiou"

        /** Keys sharing an edge or a corner: same row next door, or one row up or down and at most a key across. */
        private const val NEAR_SQUARED = 2f

        private val cache = java.util.concurrent.ConcurrentHashMap<LetterLayout, TypingCost>()

        /** The costs on [layout], worked out once per layout. */
        fun of(layout: LetterLayout): TypingCost = cache.getOrPut(layout) { TypingCost(layout) }

        val QWERTY: TypingCost get() = of(LetterLayout.QWERTY)

        /**
         * Number of edits (missing, extra, changed or swapped letters) between [a] and [b], or [max] + 1 when it is more
         * than [max]. Both must be shorter than [MAX_LEN].
         */
        fun edits(a: String, b: String, max: Int, s: Scratch): Int {
            val n = a.length
            val m = b.length
            if (Math.abs(n - m) > max) return max + 1
            val w = m + 1
            val d = s.edits
            for (j in 0..m) d[j] = j
            for (i in 1..n) {
                val row = i * w
                d[row] = i
                var rowMin = i
                for (j in 1..m) {
                    var best = d[row - w + j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                    val up = d[row - w + j] + 1
                    if (up < best) best = up
                    val left = d[row + j - 1] + 1
                    if (left < best) best = left
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                        val t = d[row - 2 * w + j - 2] + 1
                        if (t < best) best = t
                    }
                    d[row + j] = best
                    if (best < rowMin) rowMin = best
                }
                // A transposition reaches back two rows, so stop only when two rows in a row are out of range.
                if (rowMin > max && i > 1 && rowMinOf(d, row - w, m) > max) return max + 1
            }
            return minOf(d[n * w + m], max + 1)
        }

        private fun rowMinOf(d: IntArray, row: Int, m: Int): Int {
            var min = Int.MAX_VALUE
            for (j in 0..m) if (d[row + j] < min) min = d[row + j]
            return min
        }
    }
}
