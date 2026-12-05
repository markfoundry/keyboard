package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.NextWords
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer
import java.util.Random

/**
 * How the engine does on every shipped language, measured on typos made from that language's own most frequent words.
 *
 * Each word gets a fixed set of typos (seeded per word, so a run is repeatable and a change to the list moves only that word's typos): an adjacent-key substitution, a deletion, an
 * insertion of a neighbouring key, a swap of two neighbouring letters and, for a word with accented letters, the
 * accent-dropped spelling ("canción" typed "cancion"). A typo that is itself a dictionary word is left out: nothing
 * can fix it without context. The score is how often the intended word is the engine's first suggestion (top-1) or
 * among the first three (top-3), and how often autocorrect would have put it in.
 *
 * Opt-in because it builds a suggestion index per language: LANGUAGE_BENCH=1 ./gradlew testDebugUnitTest --tests '*LanguageBenchmark.typoBenchmark' --no-build-cache
 * (the variable is not a Gradle input, so without --no-build-cache a cached result of an earlier run can be replayed; add --rerun when nothing else changed)
 * The report goes to the console and to tmp/language-bench.txt. The floors below are what the run measured on
 * 2026-12-05 (after the Suggester was given its language here) minus a margin, so a change that makes a language clearly worse fails; they are not goals.
 */
class LanguageBenchmark {
    private val dir = File("src/main/assets/dict")

    /**
     * The physical letter rows of each language's phone keyboard, written here on purpose: this test must not depend on
     * the layouts the keyboard itself ships. Rows are centred (a shorter row is indented half a key per missing key), which
     * gives QWERTY its familiar stagger. Used only to decide which key a finger lands on by mistake.
     */
    private val benchKeyRows: Map<String, List<String>> = run {
        val qwerty = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val qwertz = listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")
        val swedish = listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm")
        val danish = listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm")
        mapOf(
            "en_US" to qwerty, "es" to qwerty, "pt_BR" to qwerty, "it" to qwerty, "nl" to qwerty, "pl" to qwerty,
            "ro" to qwerty,
            "de" to listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), "cs" to qwertz,
            "fr" to listOf("azertyuiop", "qsdfghjklm", "wxcvbn"),
            "tr" to listOf("ertyuıopğü", "asdfghjklşi", "zcvbnmöç"),
            "sv" to swedish, "fi" to swedish, "da" to danish, "nb" to danish,
        )
    }

    /**
     * Lowest top-1 and top-3 percentages a language may score: the measured whole number minus 5 and 3 points.
     * The run found (top-1 / top-3), with the engine as it ships (the language's own layout, accent search and
     * lowercasing): en_US 88.0 / 97.3, es 89.1 / 97.9, fr 87.6 / 97.2, de 87.3 / 96.9, pt_BR 88.9 / 97.5, it
     * 88.5 / 97.5, nl 88.5 / 97.4, tr 88.6 / 97.5, pl 91.7 / 98.3, sv 88.7 / 97.4, ro 88.7 / 97.3, cs 89.9 /
     * 97.7, da 87.4 / 96.7, nb 86.4 / 96.8, fi 90.0 / 97.8.
     */
    private val floors: Map<String, Pair<Double, Double>> = mapOf(
        "cs" to (84.0 to 94.0),
        "da" to (82.0 to 93.0),
        "de" to (82.0 to 93.0),
        "en_US" to (83.0 to 94.0),
        "es" to (84.0 to 94.0),
        "fi" to (85.0 to 94.0),
        "fr" to (82.0 to 94.0),
        "it" to (83.0 to 94.0),
        "nb" to (81.0 to 93.0),
        "nl" to (83.0 to 94.0),
        "pl" to (86.0 to 95.0),
        "pt_BR" to (83.0 to 94.0),
        "ro" to (83.0 to 94.0),
        "sv" to (83.0 to 94.0),
        "tr" to (83.0 to 94.0),
    )

    private class Typo(val kind: String, val typed: String, val target: String)

    private class Tally(val kind: String) {
        var n = 0
        var top1 = 0
        var top3 = 0
        var fixed = 0
        fun pct(k: Int) = if (n == 0) 0.0 else 100.0 * k / n
    }

    private class Result(val id: String, val words: Int, val skippedValid: Int, val all: Tally, val kinds: List<Tally>)

    private fun enabled() = System.getenv("LANGUAGE_BENCH") != null || System.getProperty("language.bench") != null

    /** Ids of every dictionary in the assets folder: `es.bin` gives `es`. */
    private fun shippedLanguages(): List<String> = (dir.listFiles() ?: emptyArray())
        .map { it.name }.filter { it.endsWith(".bin") && !it.endsWith(".next.bin") }
        .map { it.removeSuffix(".bin") }.sorted()

    /** Always on and fast: every dictionary loads, looks words up, and its next-word table belongs to it. */
    @Test fun everyShippedDictionaryLoadsAndItsNextWordTableMatches() {
        val ids = shippedLanguages()
        assertTrue("no dictionaries found under $dir", ids.isNotEmpty())
        for (id in ids) {
            val dict = Dictionary.load(File(dir, "$id.bin").inputStream())
            assertTrue("$id: only ${dict.size} words", dict.size > 5_000)
            for (i in 0 until dict.size step 37) assertEquals("$id: word $i is not found by its own key", i, dict.indexOf(dict.key(i)))
            val next = File(dir, "$id.next.bin")
            if (next.exists()) {
                assertNotNull("$id.next.bin does not match $id.bin", NextWords.load(next.inputStream(), dict.crc, dict.size))
            }
        }
    }

    private fun shipped(id: String) = Dictionary.load(File(dir, "$id.bin").inputStream())

    /** Always on: German nouns the Tatoeba sentences capitalise are shown capitalised, and a capital the sentences contradict is gone. */
    @Test fun shippedDictionariesShowTheCapitalsTheSentencesUse() {
        val de = shipped("de")
        for (w in listOf("auto", "bus", "plan", "chef", "tasse", "baby", "dame", "taxi", "ball", "mama", "radio", "pizza", "minute")) {
            val i = de.indexOf(w)
            assertTrue("de: $w is missing", i >= 0)
            assertEquals("de: $w", w.replaceFirstChar { it.uppercase() }, de.display(i))
        }
        val others = listOf(Triple("tr", "yoruldum", "yoruldum"), Triple("tr", "istanbul", "İstanbul"), Triple("es", "os", "os"),
            Triple("it", "malta", "Malta"), Triple("it", "usa", "usa"))
        for ((id, key, shown) in others) {
            val dict = shipped(id)
            val i = dict.indexOf(key)
            assertTrue("$id: $key is missing", i >= 0)
            assertEquals("$id: $key", shown, dict.display(i))
        }
    }

    /** Always on: everyday words the AOSP lists mark "possibly offensive" are suggested like any other, vulgar ones are still hidden. */
    @Test fun shippedDictionariesOnlyHideWhatIsVulgar() {
        val everyday = mapOf(
            "de" to listOf("kommen", "gekommen", "böse", "extrem", "schritt", "jüdisch", "bisexuell"),
            "fr" to listOf("sein", "bande", "relation", "séries", "professionnelle"),
            "es" to listOf("serie", "perro", "amarillo", "huevo", "escolar"),
            "sv" to listOf("skrev", "svart", "full", "serie"),
            "tr" to listOf("açtı", "dudak"),
            "pl" to listOf("kakao", "uczennica"),
            "nl" to listOf("racistisch", "achterdeur"),
        )
        for ((id, words) in everyday) {
            val dict = shipped(id)
            for (w in words) {
                val i = dict.indexOf(w)
                assertTrue("$id: $w is missing", i >= 0)
                assertTrue("$id: $w is marked offensive", !dict.isOffensive(i))
            }
        }
        val vulgar = mapOf("de" to "scheiße", "fr" to "putain", "es" to "mierda", "it" to "cazzo", "pl" to "kurwa", "tr" to "fahişe")
        for ((id, w) in vulgar) {
            val dict = shipped(id)
            val i = dict.indexOf(w)
            assertTrue("$id: $w is missing", i >= 0)
            assertTrue("$id: $w is not marked offensive", dict.isOffensive(i))
        }
    }

    @Test fun typoBenchmark() {
        assumeTrue("set LANGUAGE_BENCH=1 to run the per-language typo benchmark", enabled())
        val out = StringBuilder()
        out.appendLine("%-6s %6s %6s | %7s %7s %7s | %s".format("lang", "words", "typos", "top-1", "top-3", "fixed", "top-1 / top-3 by kind (sub del ins swap accent)"))
        val failures = ArrayList<String>()
        for (id in shippedLanguages()) {
            val rows = benchKeyRows[id] ?: continue
            val r = run(id, rows)
            val by = r.kinds.joinToString("  ") { "%s %.0f/%.0f".format(it.kind, it.pct(it.top1), it.pct(it.top3)) }
            out.appendLine("%-6s %6d %6d | %6.1f%% %6.1f%% %6.1f%% | %s".format(
                id, r.words, r.all.n, r.all.pct(r.all.top1), r.all.pct(r.all.top3), r.all.pct(r.all.fixed), by))
            val floor = floors[id]
            if (floor != null) {
                if (r.all.pct(r.all.top1) < floor.first) failures += "$id top-1 ${r.all.pct(r.all.top1)} < ${floor.first}"
                if (r.all.pct(r.all.top3) < floor.second) failures += "$id top-3 ${r.all.pct(r.all.top3)} < ${floor.second}"
            }
        }
        print(out)
        File("../tmp").takeIf { it.isDirectory }?.let { File(it, "language-bench.txt").writeText(out.toString()) }
        assertTrue("below the floors: $failures", failures.isEmpty())
    }

    private fun run(id: String, rows: List<String>): Result {
        val dict = Dictionary.load(File(dir, "$id.bin").inputStream())
        val next = File(dir, "$id.next.bin").takeIf { it.exists() }?.let { NextWords.load(it.inputStream(), dict.crc, dict.size) }
        val whitelist = if (id == "en_US") Assets.whitelist else emptyMap()
        val suggester = Suggester(dict, whitelist, UserWords(null), next, Languages.byId(id)) // the engine as it ships: layout, accents, lowercasing

        val targets = frequentWords(dict, WORDS)
        val typos = ArrayList<Typo>()
        var skipped = 0
        val keys = KeyMap(rows)
        // One seed per word: adding or dropping a word from the list does not change the typos made from the others.
        for (word in targets) for (t in typosOf(word, keys, Random(SEED xor id.hashCode().toLong() xor word.hashCode().toLong()))) {
            if (dict.indexOf(t.typed) >= 0) skipped++ else typos += t
        }
        val all = Tally("all")
        val kinds = KINDS.map { Tally(it) }
        for (t in typos) {
            val r = suggester.suggest(t.typed)
            val top1 = r.items.firstOrNull()?.equals(t.target, ignoreCase = true) == true
            val top3 = r.items.take(3).any { it.equals(t.target, ignoreCase = true) }
            val fixed = r.autocorrect?.equals(t.target, ignoreCase = true) == true
            for (tally in listOf(all, kinds[KINDS.indexOf(t.kind)])) {
                tally.n++
                if (top1) tally.top1++
                if (top3) tally.top3++
                if (fixed) tally.fixed++
            }
        }
        return Result(id, targets.size, skipped, all, kinds)
    }

    /** The [count] most frequent words of 4 to 12 letters, in a fixed order: plain letters only, no acronyms, nothing offensive. */
    private fun frequentWords(dict: Dictionary, count: Int): List<String> =
        (0 until dict.size)
            .filter { i ->
                val k = dict.key(i)
                k.length in 4..12 && k.all { it.isLetter() } && !dict.isOffensive(i) &&
                    dict.display(i).count { it.isUpperCase() } < 2
            }
            .sortedWith(compareBy({ -dict.freq(it) }, { dict.key(it) }))
            .take(count).map { dict.key(it) }

    /** Which keys touch which: neighbours are within 1.14 key widths on a centred, staggered grid. */
    private class KeyMap(rows: List<String>) {
        val neighbours = HashMap<Char, List<Char>>()

        init {
            val width = rows.maxOf { it.length }
            val at = HashMap<Char, Pair<Double, Double>>()
            for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) at[c] = i + (width - row.length) / 2.0 to r.toDouble()
            for ((c, p) in at) {
                neighbours[c] = at.filter { (o, q) ->
                    val dx = p.first - q.first
                    val dy = p.second - q.second
                    o != c && dx * dx + dy * dy <= 1.3
                }.keys.sorted()
            }
        }
    }

    private fun typosOf(word: String, keys: KeyMap, rnd: Random): List<Typo> {
        val out = ArrayList<Typo>()
        val n = word.length
        // Substitution: a letter replaced by a key next to it.
        val typeable = word.indices.filter { keys.neighbours[word[it]]?.isNotEmpty() == true }
        if (typeable.isNotEmpty()) {
            val p = typeable[rnd.nextInt(typeable.size)]
            val near = keys.neighbours.getValue(word[p])
            out += Typo("sub", word.substring(0, p) + near[rnd.nextInt(near.size)] + word.substring(p + 1), word)
        }
        // Deletion: a letter left out.
        val d = rnd.nextInt(n)
        out += Typo("del", word.removeRange(d, d + 1), word)
        // Insertion: a key next to the one being typed hit as well.
        val ins = rnd.nextInt(n)
        val beside = keys.neighbours[word[ins]]
        if (!beside.isNullOrEmpty()) out += Typo("ins", word.substring(0, ins) + beside[rnd.nextInt(beside.size)] + word.substring(ins), word)
        // Swap of two neighbouring letters that differ.
        val swaps = (0 until n - 1).filter { word[it] != word[it + 1] }
        if (swaps.isNotEmpty()) {
            val s = swaps[rnd.nextInt(swaps.size)]
            out += Typo("swap", word.substring(0, s) + word[s + 1] + word[s] + word.substring(s + 2), word)
        }
        // Accents left off, the way a keyboard without the letter (or a hurried thumb) writes it.
        val plain = dropAccents(word)
        if (plain != word) out += Typo("accent", plain, word)
        return out.filter { it.typed != it.target && it.typed.length >= 3 }
    }

    private fun dropAccents(word: String): String {
        val sb = StringBuilder()
        for (c in word) when (c) {
            'ß' -> sb.append("ss")
            'æ' -> sb.append("ae")
            'œ' -> sb.append("oe")
            'ø' -> sb.append('o')
            'ł' -> sb.append('l')
            'ı' -> sb.append('i')
            'đ' -> sb.append('d')
            else -> sb.append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD).filter { it.code < 0x300 || it.code > 0x36F })
        }
        return sb.toString()
    }

    private companion object {
        const val WORDS = 1500
        const val SEED = 20261205L
        val KINDS = listOf("sub", "del", "ins", "swap", "accent")
    }
}
