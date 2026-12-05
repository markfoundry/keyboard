package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.Suggester
import java.io.File

/** The typo sets and valid-word guard set that autocorrect is measured against, and the measurements themselves. */
object CorrectionBench {
    class Case(val typo: String, val target: String, val source: String)

    class Score(val name: String, val n: Int, val fixed: Int, val top3: Int, val wrong: Int) {
        private fun pct(k: Int) = if (n == 0) 0.0 else 100.0 * k / n
        override fun toString() = "%-10s n=%5d  autocorrect=%5.1f%%  top3=%5.1f%%  wrong-fix=%5.1f%%"
            .format(name, n, pct(fixed), pct(top3), pct(wrong))
    }

    private val resources = File("src/test/resources/corrections")
    private val WORD = Regex("[a-z']+")

    /** The committed, hand-written keyboard slips. A space in the target is a missed space bar. */
    fun sample(): List<Case> = File(resources, "typos_sample.tsv").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line -> line.split('\t').let { Case(it[0], it[1], "sample") } }

    /** Real words, names, slang and technical terms that must never be autocorrected. */
    fun guard(): List<String> = File(resources, "valid_words.txt").readLines()
        .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    /**
     * Public misspelling lists downloaded into tmp/typos (never committed), or null when they are not there.
     * Pairs whose typo is itself a dictionary word, or whose target is not one, are dropped: nothing can fix those
     * without context. Each pair counts once, under the first source that lists it.
     */
    fun public(dict: Dictionary): List<Case>? {
        val dir = File("../tmp/typos")
        if (!dir.isDirectory) return null
        val seen = HashSet<String>()
        val out = ArrayList<Case>()
        fun add(typo: String, target: String, source: String) {
            val t = typo.trim().lowercase()
            val r = target.trim().lowercase()
            if (t == r || !WORD.matches(t) || !WORD.matches(r)) return
            if (dict.indexOf(t) >= 0 || dict.indexOf(r) < 0) return
            if (seen.add("$t\t$r")) out += Case(t, r, source)
        }
        for ((file, source) in listOf("wikipedia.dat" to "wikipedia", "aspell.dat" to "aspell")) {
            var target: String? = null
            File(dir, file).takeIf { it.exists() }?.forEachLine { line ->
                if (line.startsWith("$")) target = line.substring(1) else target?.let { add(line, it, source) }
            }
        }
        for (file in listOf("spell-testset1.txt", "spell-testset2.txt")) {
            File(dir, file).takeIf { it.exists() }?.forEachLine { line ->
                val colon = line.indexOf(':')
                if (colon > 0) line.substring(colon + 1).trim().split(Regex("\\s+")).forEach { add(it, line.substring(0, colon), "norvig") }
            }
        }
        return out
    }

    /** Every third entry: the weights are tuned on the rest ([held] false) and checked on these. */
    fun <T> split(all: List<T>, held: Boolean): List<T> = all.filterIndexed { i, _ -> (i % 3 == 2) == held }

    fun score(name: String, s: Suggester, cases: List<Case>): Score {
        var fixed = 0
        var top3 = 0
        var wrong = 0
        for (c in cases) {
            val r = s.suggest(c.typo)
            val fix = r.autocorrect
            if (fix != null && fix.equals(c.target, ignoreCase = true)) fixed++ else if (fix != null) wrong++
            if (r.items.take(3).any { it.equals(c.target, ignoreCase = true) }) top3++
        }
        return Score(name, cases.size, fixed, top3, wrong)
    }

    /**
     * Guard words the keyboard would change, as "typed -> replacement". With [atStart] each word is typed the way
     * auto-capital sends it at the start of a sentence: first letter capitalised.
     */
    fun overCorrections(s: Suggester, words: List<String>, atStart: Boolean = false): List<String> = words.mapNotNull { w ->
        val typed = if (atStart) w.replaceFirstChar { it.uppercaseChar() } else w
        s.suggest(typed, null, atStart).autocorrect?.takeIf { !it.equals(typed, ignoreCase = true) }?.let { "$typed -> $it" }
    }

    /** 99th percentile of suggest() time in ms over every 1-12 letter prefix of [words], after a warm-up pass. */
    fun latencyP99(s: Suggester, words: List<String>): Double {
        val inputs = LinkedHashSet<String>()
        for (w in words) for (n in 1..minOf(12, w.length)) inputs += w.substring(0, n)
        val list = inputs.toList()
        repeat(2) { list.forEach { s.suggest(it) } }
        val t = DoubleArray(list.size)
        list.forEachIndexed { i, w ->
            val t0 = System.nanoTime()
            s.suggest(w)
            t[i] = (System.nanoTime() - t0) / 1e6
        }
        t.sort()
        return t[minOf(t.size - 1, (t.size * 0.99).toInt())]
    }
}
