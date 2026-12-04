package com.markfoundry.keyboard.engine

/**
 * What the suggestion bar needs for the word being typed.
 * [items] is best first (at most 3). [autocorrect] is what a space or punctuation key would replace the word with.
 */
class Result(
    val typed: String,
    val typedValid: Boolean,
    val items: List<String>,
    val autocorrect: String?,
)

/** Keys next to each key on a QWERTY layout, plus vowel-for-vowel swaps (the classic "definately" mistake). */
object Neighbors {
    private const val VOWELS = "aeiou"
    private val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowOffset = floatArrayOf(0f, 0.25f, 0.75f)
    private val table: Map<Char, String>

    init {
        val t = HashMap<Char, String>()
        for (r in rows.indices) for (i in rows[r].indices) {
            val c = rows[r][i]
            val x = i + rowOffset[r]
            val sb = StringBuilder()
            for (r2 in rows.indices) for (j in rows[r2].indices) {
                val c2 = rows[r2][j]
                if (c2 == c) continue
                if (Math.abs(r2 - r) <= 1 && Math.abs(j + rowOffset[r2] - x) <= 1.25f) sb.append(c2)
            }
            if (c in VOWELS) VOWELS.forEach { v -> if (v != c && sb.indexOf(v.toString()) < 0) sb.append(v) }
            t[c] = sb.toString()
        }
        table = t
    }

    fun of(c: Char): String = table[c] ?: ""
}

class Suggester(
    private val dict: Dictionary,
    private val whitelist: Map<String, String>,
    private val user: UserWords,
    private val next: NextWords? = null,
) {
    private class Cand(val text: String, var score: Int, val isCorrection: Boolean)

    /**
     * Suggestions for [typed]. [prev] is the word before it (lowercase) and [atStart] says it begins a sentence;
     * both only nudge the ranking and decide what is offered when nothing has been typed yet.
     */
    fun suggest(typed: String, prev: String? = null, atStart: Boolean = false): Result {
        if (typed.isEmpty()) return Result("", true, predictNext(prev, atStart), null)
        val key = typed.lowercase()
        val exact = dict.indexOf(key)
        val valid = exact >= 0 || user.isKnown(key)
        val follow = followers(prev)
        val cands = LinkedHashMap<String, Cand>()

        fun add(text: String, score: Int, correction: Boolean) {
            val k = text.lowercase()
            val c = cands[k]
            if (c == null) cands[k] = Cand(text, score, correction) else if (score > c.score) c.score = score
        }

        // The word itself, when it is a real word, always stays in the running.
        if (exact >= 0) add(applyCase(typed, dict.display(exact)), dict.freq(exact) + TYPED_BONUS + context(follow, exact), false)
        else if (valid) add(typed, USER_SCORE_BASE + TYPED_BONUS, false)

        completions(key, exact, follow).forEach { (i, score) -> add(applyCase(typed, dict.display(i)), score, false) }
        user.withPrefix(key, 3).forEach { (w, n) -> add(applyCase(typed, w), USER_SCORE_BASE + minOf(n, 20), false) }

        if (!valid) {
            whitelist[key]?.let { add(applyCase(typed, it), WHITELIST_SCORE, true) }
            if (key.length >= 2) edits(key, typed, follow, ::add)
        }

        val ranked = cands.values.sortedByDescending { it.score }
        val best = ranked.firstOrNull()
        val autocorrect = if (!valid && best != null && best.isCorrection &&
            (best.score >= WHITELIST_SCORE || (key.length >= 3 && best.score >= MIN_AUTOCORRECT_SCORE))
        ) best.text else null

        return Result(typed, valid, ranked.take(3).map { it.text }, autocorrect)
    }

    /** What is likely to come next after [prev] (or at the start of a sentence), padded with common words. */
    fun predictNext(prev: String?, atStart: Boolean): List<String> {
        val ids = if (atStart) next?.startFollowers() ?: NO_IDS else followers(prev)
        val out = ArrayList<String>(3)
        for (id in ids) if (!dict.isOffensive(id)) out += dict.display(id)
        for (w in if (atStart) STARTERS else COMMON) if (out.size < 3 && out.none { it.equals(w, ignoreCase = true) }) out += w
        return out.take(3)
    }

    private fun followers(prev: String?): IntArray {
        if (prev == null || next == null) return NO_IDS
        val id = dict.indexOf(prev)
        return if (id < 0) NO_IDS else next.follow(id)
    }

    private fun context(follow: IntArray, id: Int): Int = if (follow.contains(id)) CONTEXT_BONUS else 0

    private fun completions(key: String, exact: Int, follow: IntArray): List<Pair<Int, Int>> {
        val prefix = key.toByteArray(Charsets.UTF_8)
        val top = ArrayList<Pair<Int, Int>>(MAX_COMPLETIONS + 1)
        var i = dict.lowerBound(prefix)
        var scanned = 0
        while (i < dict.size && scanned < MAX_SCAN && dict.startsWith(i, prefix)) {
            if (i != exact && !dict.isOffensive(i)) {
                val score = dict.freq(i) - (dict.keyLen(i) - prefix.size) * EXTRA_CHAR_PENALTY + context(follow, i)
                if (top.size < MAX_COMPLETIONS || score > top.last().second) {
                    var pos = top.size
                    while (pos > 0 && top[pos - 1].second < score) pos--
                    top.add(pos, i to score)
                    if (top.size > MAX_COMPLETIONS) top.removeAt(top.size - 1)
                }
            }
            i++
            scanned++
        }
        return top
    }

    /** Every word one keystroke away from [key] (missing, extra, swapped or neighbouring letter), penalised by edit kind. */
    private fun edits(key: String, typed: String, follow: IntArray, add: (String, Int, Boolean) -> Unit) {
        fun probe(variant: String, penalty: Int) {
            if (variant.isEmpty()) return
            val i = dict.indexOf(variant)
            if (i < 0 || dict.isOffensive(i)) return
            add(applyCase(typed, dict.display(i)), dict.freq(i) - penalty + context(follow, i), true)
        }

        val n = key.length
        for (i in 0 until n) {
            val first = if (i == 0) FIRST_LETTER_PENALTY else 0
            probe(key.removeRange(i, i + 1), DELETE_PENALTY + first)
            for (c in Neighbors.of(key[i])) probe(key.substring(0, i) + c + key.substring(i + 1), SUBSTITUTE_PENALTY + first)
        }
        for (i in 0 until n - 1) {
            if (key[i] == key[i + 1]) continue
            val swapped = key.substring(0, i) + key[i + 1] + key[i] + key.substring(i + 2)
            probe(swapped, TRANSPOSE_PENALTY + if (i == 0) FIRST_LETTER_PENALTY else 0)
        }
        for (i in 0..n) {
            val first = if (i == 0) FIRST_LETTER_PENALTY else 0
            for (c in INSERTABLE) {
                probe(key.substring(0, i) + c + key.substring(i), (if (c == '\'') APOSTROPHE_PENALTY else INSERT_PENALTY) + first)
            }
        }
    }

    companion object {
        val STARTERS = listOf("I", "The", "I'm")
        private val COMMON = listOf("the", "and", "I")
        private val NO_IDS = IntArray(0)

        private const val INSERTABLE = "abcdefghijklmnopqrstuvwxyz'"
        private const val MAX_COMPLETIONS = 5
        private const val MAX_SCAN = 8000
        private const val EXTRA_CHAR_PENALTY = 3
        private const val TYPED_BONUS = 20
        private const val USER_SCORE_BASE = 140
        private const val WHITELIST_SCORE = 1000
        private const val MIN_AUTOCORRECT_SCORE = 45
        private const val CONTEXT_BONUS = 12
        private const val DELETE_PENALTY = 40
        private const val INSERT_PENALTY = 42
        private const val SUBSTITUTE_PENALTY = 32
        private const val TRANSPOSE_PENALTY = 22
        private const val APOSTROPHE_PENALTY = 12
        private const val FIRST_LETTER_PENALTY = 15

        private val STANDALONE_I = Regex("^i('(m|ll|ve|d))?$")

        /** Match the way the user capitalised: "Teh" -> "The", "TEH" -> "THE", "teh" -> "the". */
        fun applyCase(typed: String, word: String): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } && typed.any { it.isLetter() } -> word.uppercase()
            typed.isNotEmpty() && typed[0].isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
            else -> word
        }

        /** "i" and "i'm" are always written with a capital I. */
        fun fixStandaloneI(word: String): String =
            if (STANDALONE_I.matches(word)) "I" + word.substring(1) else word
    }
}
