package com.markfoundry.keyboard.engine

/**
 * What the suggestion bar needs for the word being typed.
 * [items] is best first (at most 3). [autocorrect] is what a space or punctuation key would replace the word with. It is
 * also set for a valid word: a name typed in lowercase gets its capital ("india" -> "India").
 *
 * [split] is set when the word looks like two words with the space missed: "helloworld" gives ("hello", "world").
 * Both halves are dictionary words, as a pair they outscore every single-word candidate, and the guess passes its
 * own confidence test. The first half is cased the way the word was typed. It is a proposal only: when it is set,
 * [autocorrect] is null, and the caller decides whether to apply it, for example by replacing the typed word with
 * `split.first + " " + split.second` on space, the same way it applies [autocorrect].
 */
class Result(
    val typed: String,
    val typedValid: Boolean,
    val items: List<String>,
    val autocorrect: String?,
    val split: Pair<String, String>? = null,
)

class Suggester(
    private val dict: Dictionary,
    private val whitelist: Map<String, String>,
    private val user: UserWords,
    private val next: NextWords? = null,
    /**
     * The language of [dict]: its keys decide which letters are neighbours, and its padding words are offered when
     * nothing else fits (empty bar, no prefix), at the start of a sentence too. English has none and keeps
     * [STARTERS] at a sentence start, "the", "and", "I" elsewhere.
     */
    private val lang: LanguageSpec = Languages.ENGLISH,
    /**
     * Whether a lowercase word that is not in [dict] is a word of another language the user types in. Such a word is
     * valid: never corrected, never shown as unknown. Called on the lookup thread, so it must only look things up.
     */
    private val alsoValid: (String) -> Boolean = { false },
) {
    /** Built on first use per dictionary (under 100 ms on a desktop JVM), so construct this off the main thread. */
    private val index = DeleteIndex.of(dict)
    private val costs = TypingCost.of(lang.layout)

    /**
     * [edits] is the edit distance from the typed word for a correction, 0 otherwise. [id] is the dictionary word a
     * correction came from (-1 for anything else): [text] is cased like the typed word, and lowercasing it again
     * does not give the key back in every language (Turkish "Işık" is filed under "ışık").
     */
    private class Cand(val text: String, var score: Int, val isCorrection: Boolean, var edits: Int, val id: Int)

    /**
     * Suggestions for [typed]. [prev] is the word before it (lowercase) and [atStart] says it begins a sentence;
     * both only nudge the ranking and decide what is offered when nothing has been typed yet.
     */
    fun suggest(typed: String, prev: String? = null, atStart: Boolean = false): Result {
        if (typed.isEmpty()) return Result("", true, predictNext(prev, atStart), null)
        val key = lang.lower(typed)
        val exact = dict.indexOf(key)
        if (exact < 0) elided(typed, key)?.let { return it }
        val valid = exact >= 0 || user.isKnown(key) || isPossessiveOfKnown(key) || alsoValid(key)
        val follow = followers(prev)
        val mine = if (prev == null) emptyList() else user.followers(lang.lower(prev))
        val cands = LinkedHashMap<String, Cand>()

        fun add(text: String, base: Int, correction: Boolean, edits: Int, id: Int = -1) {
            val k = lang.lower(text)
            // What the user wrote after the previous word at least twice counts for more than a pair from the table.
            val score = if (!correction && k in mine) base + PERSONAL_BONUS else base
            val c = cands[k]
            if (c == null) cands[k] = Cand(text, score, correction, edits, id)
            else if (score > c.score) { c.score = score; c.edits = edits }
        }

        // The word itself, when it is a real word, always stays in the running.
        if (exact >= 0) add(cased(typed, dict.display(exact)), dict.freq(exact) + TYPED_BONUS + context(follow, exact), false, 0)
        else if (valid) add(typed, USER_SCORE_BASE + TYPED_BONUS, false, 0)

        completions(key, exact, follow, if (valid) 0 else COMPLETION_PENALTY).forEach { (i, score) -> add(cased(typed, dict.display(i)), score, false, 0) }
        user.withPrefix(key, 3).forEach { (w, n) -> add(cased(typed, w), USER_SCORE_BASE + minOf(n, 20), false, 0) }
        for (w in mine) if (w.length > key.length && w.startsWith(key)) {
            val id = dict.indexOf(w)
            if (id >= 0 && !dict.isOffensive(id)) add(cased(typed, dict.display(id)), dict.freq(id) - (w.length - key.length) * EXTRA_CHAR_PENALTY, false, 0)
        }

        if (!valid) {
            // Capitals and digits read as a code or an acronym ("OS", "AMD"), so the whitelist may only add the
            // punctuation it is missing ("IM" -> "I'M"), never change a letter ("OS" -> "IS").
            whitelist[key]?.takeIf { mayAutocorrect(typed) || sameLetters(key, it) }?.let { add(cased(typed, it), WHITELIST_SCORE, true, 0) }
            if (key.length >= 2 && key.length < TypingCost.MAX_LEN) {
                val fix = { text: String, score: Int, edits: Int, id: Int -> add(text, score, true, edits, id) }
                corrections(key, typed, follow, fix)
                accentCorrections(key, typed, follow, fix)
            }
        }

        val ranked = cands.values.sortedByDescending { it.score }
        val best = ranked.firstOrNull()
        val whitelisted = best != null && best.isCorrection && best.score >= WHITELIST_SCORE
        val split = if (valid || whitelisted || !mayAutocorrect(typed)) null else split(key, typed, best?.score ?: Int.MIN_VALUE)
        val autocorrect = when {
            isLowercaseName(typed, key, exact) -> dict.display(exact)
            valid || best == null || !best.isCorrection -> null
            whitelisted -> best.text
            split != null || key.length < 3 || !mayAutocorrect(typed) -> null
            isAcronym(best.text) -> null
            ranked.size > 1 && best.score - ranked[1].score < MIN_MARGIN -> null
            confidence(best.score, key.length, best.edits, best.text.length) >= threshold(typed, best.id, atStart) -> best.text
            else -> null
        }
        return Result(typed, valid, ranked.take(3).map { it.text }, autocorrect, split)
    }

    private fun cased(typed: String, word: String) = applyCase(typed, word, lang)

    /**
     * "l'hmme", "dell'ano": in a language that elides, what follows the apostrophe is a word of its own. It is looked
     * up alone and the elided word is put back in front of every answer, exactly as it was typed. Null when [typed]
     * ([key] in lowercase) is not such a word, or is one the user taught the keyboard whole.
     */
    private fun elided(typed: String, key: String): Result? {
        if (lang.elisions.isEmpty()) return null
        val at = key.indexOf('\'')
        if (at <= 0 || key.substring(0, at) !in lang.elisions || user.isKnown(key)) return null
        val head = typed.substring(0, at + 1)
        val tail = typed.substring(at + 1)
        if (tail.isEmpty()) return Result(typed, true, emptyList(), null)
        val r = suggest(tail)
        return Result(typed, r.typedValid, r.items.map { head + it }, r.autocorrect?.let { head + it }, r.split?.let { (head + it.first) to it.second })
    }

    /**
     * What is likely to come next after [prev] (or at the start of a sentence): the user's own pairs seen at least
     * twice first, then the next-word table, padded with common words.
     */
    fun predictNext(prev: String?, atStart: Boolean): List<String> {
        val out = ArrayList<String>(3)
        fun offer(w: String) { if (out.size < 3 && out.none { it.equals(w, ignoreCase = true) }) out += w }
        if (!atStart && prev != null) for (w in user.followers(lang.lower(prev))) personal(w)?.let(::offer)
        val ids = if (atStart) next?.startFollowers() ?: NO_IDS else followers(prev)
        for (id in ids) if (id < dict.size && !dict.isOffensive(id)) offer(dict.display(id))
        for (w in lang.padding ?: if (atStart) STARTERS else COMMON) offer(w)
        return out
    }

    /** A word from the user's pairs as it should be offered, or null when it is not (or no longer) a word. */
    private fun personal(w: String): String? {
        val id = dict.indexOf(w)
        return when {
            id >= 0 -> if (dict.isOffensive(id)) null else dict.display(id)
            user.isKnown(w) -> w
            else -> null
        }
    }

    /**
     * "india" -> "India": a name typed all in lowercase. Ordinary words with a capital ("march", "polish") are not names,
     * and neither is one the user has taught the keyboard in lowercase (learning it after an undo keeps "dev" as typed).
     */
    private fun isLowercaseName(typed: String, key: String, exact: Int): Boolean =
        exact >= 0 && typed == key && next?.isName(exact) == true && dict.display(exact) != key && !user.isKnown(key)

    /**
     * How sure ([confidence]) a correction of the unknown word [typed] into the dictionary word [id] must be before it
     * is applied without asking. Never into a rare name: what was typed is as likely a name the dictionary lacks ("Pooja" is not
     * "Poona"); a rare word is fine ("exagerate"), and in Hinglish most words are rare. A capital the user chose
     * (auto-capital comes at the start of a sentence) says a name was meant, so anything but a name must be much
     * surer: "Jhon" becomes "John" and "Teh" "The", "Sagar" does not become "Sugar". A short unknown word is more
     * often slang or an abbreviation ("pls", "bruh") than a long one.
     */
    private fun threshold(typed: String, id: Int, atStart: Boolean): Float {
        val name = id >= 0 && dict.display(id)[0].isUpperCase()
        return when {
            id < 0 || name && dict.freq(id) < MIN_NAME_FREQ -> Float.MAX_VALUE
            !atStart && typed[0].isUpperCase() && !name -> CHOSEN_CAPITAL_THRESHOLD
            typed.length <= SHORT_WORD -> SHORT_THRESHOLD
            else -> AUTOCORRECT_THRESHOLD
        }
    }

    private fun followers(prev: String?): IntArray {
        if (prev == null || next == null) return NO_IDS
        val id = dict.indexOf(prev)
        return if (id < 0) NO_IDS else next.follow(id)
    }

    private fun context(follow: IntArray, id: Int): Int = if (follow.contains(id)) CONTEXT_BONUS else 0

    /** "Amazon's", "Priya's" (once learned): the possessive of a known word is a word too. */
    private fun isPossessiveOfKnown(key: String): Boolean {
        if (key.length < 3 || !key.endsWith("'s")) return false
        val base = key.substring(0, key.length - 2)
        return dict.indexOf(base) >= 0 || user.isKnown(base)
    }

    private fun completions(key: String, exact: Int, follow: IntArray, penalty: Int): List<Pair<Int, Int>> {
        val prefix = key.toByteArray(Charsets.UTF_8)
        val top = ArrayList<Pair<Int, Int>>(MAX_COMPLETIONS + 1)
        var i = dict.lowerBound(prefix)
        var scanned = 0
        while (i < dict.size && scanned < MAX_SCAN && dict.startsWith(i, prefix)) {
            if (i != exact && !dict.isOffensive(i)) {
                val score = dict.freq(i) - (dict.keyLen(i) - prefix.size) * EXTRA_CHAR_PENALTY + context(follow, i) - penalty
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

    /**
     * Dictionary words within one edit of [key] (two when both are at least [DeleteIndex.LONG_WORD] letters), scored
     * as frequency minus the typing cost of getting from the word to what was typed.
     */
    private fun corrections(key: String, typed: String, follow: IntArray, add: (String, Int, Int, Int) -> Unit) {
        val long = key.length >= DeleteIndex.LONG_WORD
        val scratch = TypingCost.Scratch()
        for (id in index.candidates(key, if (long) 2 else 1)) {
            val word = dict.key(id)
            val max = if (long && word.length >= DeleteIndex.LONG_WORD) 2 else 1
            val edits = TypingCost.edits(key, word, max, scratch)
            if (edits == 0 || edits > max) continue
            val penalty = Math.round(costs.cost(key, word, scratch) * UNITS_PER_COST)
            add(cased(typed, dict.display(id)), dict.freq(id) - penalty + context(follow, id), edits, id)
        }
    }

    /**
     * Dictionary words that are [key] under other accents ("ucuncu" for "üçüncü", "prilis" for "příliš"): people
     * leave accents to the keyboard, and a word can need more of them than [corrections] allows edits. Every letter
     * is tried as itself, plain, and with each accent the language writes on it, following only spellings some word
     * begins with, so the search stays a handful of dictionary probes. However many accents were put back, it counts
     * as one edit: it is one habit, not several slips.
     */
    private fun accentCorrections(key: String, typed: String, follow: IntArray, add: (String, Int, Int, Int) -> Unit) {
        val accents = lang.accents
        if (accents.isEmpty()) return
        val buf = ByteArray(key.length * 2)
        val scratch = TypingCost.Scratch()
        var budget = ACCENT_PROBES
        fun walk(i: Int, len: Int, changed: Boolean) {
            if (i == key.length) {
                val id = dict.firstWithPrefix(buf, len)
                if (!changed || id < 0 || dict.keyLen(id) != len || dict.isOffensive(id)) return
                val penalty = Math.round(costs.cost(key, dict.key(id), scratch) * UNITS_PER_COST)
                add(cased(typed, dict.display(id)), dict.freq(id) - penalty + context(follow, id), 1, id)
                return
            }
            val c = key[i]
            val plain = Letters.fold(c)
            val options = if (c.isLetter()) (c.toString() + plain + (accents[plain] ?: "")) else c.toString()
            for ((n, o) in options.withIndex()) {
                if (o.code >= 0x800 || options.indexOf(o) != n) continue
                var end = len
                if (o.code < 0x80) buf[end++] = o.code.toByte()
                else { buf[end++] = (0xC0 or (o.code shr 6)).toByte(); buf[end++] = (0x80 or (o.code and 0x3F)).toByte() }
                if (--budget < 0) return
                if (dict.firstWithPrefix(buf, end) >= 0) walk(i + 1, end, changed || o != c)
            }
        }
        walk(0, 0, false)
    }

    /** The best way to read [key] as two dictionary words, if it beats [toBeat] and is confident enough. */
    private fun split(key: String, typed: String, toBeat: Int): Pair<String, String>? {
        if (key.length < 3 || key.any { !it.isLetter() }) return null
        var bestScore = Int.MIN_VALUE
        var bestAt = -1
        var bestLeft = -1
        var bestRight = -1
        for (i in 1 until key.length) {
            val l = dict.indexOf(key.substring(0, i))
            if (l < 0 || !splitHalf(l)) continue
            val r = dict.indexOf(key.substring(i))
            if (r < 0 || !splitHalf(r)) continue
            // A one-letter half ("a", "I") only counts when the pair is a known phrase: "a parent" is "apparent".
            val pair = context(nextOf(l), r)
            if ((i == 1 || i == key.length - 1) && pair == 0) continue
            // Each word pays its own language cost, plus LatinIME's price for a missed space and for a two-word guess.
            val score = dict.freq(l) + dict.freq(r) - MAX_FREQ - SPLIT_PENALTY + pair
            if (score > bestScore) { bestScore = score; bestAt = i; bestLeft = l; bestRight = r }
        }
        if (bestAt < 0 || bestScore <= toBeat) return null
        if (confidence(bestScore, key.length, 1, key.length + 1) < SPLIT_THRESHOLD) return null
        return cased(typed, dict.display(bestLeft)) to dict.display(bestRight)
    }

    private fun nextOf(id: Int): IntArray = next?.follow(id) ?: NO_IDS

    private fun splitHalf(id: Int): Boolean = !dict.isOffensive(id) && dict.freq(id) >= SPLIT_MIN_FREQ && !isAcronym(dict.display(id))

    /**
     * LatinIME's autocorrect test: how good the candidate is (1 minus its total cost over the most an input of
     * [typedLen] letters may cost), times 1 minus the share of the suggestion the edits changed.
     */
    private fun confidence(score: Int, typedLen: Int, edits: Int, suggestionLen: Int): Float {
        val cost = (MAX_FREQ - score) / UNITS_PER_COST
        val quality = 1f - cost / (TypingCost.LANGUAGE_WEIGHT + typedLen * TypingCost.MAX_OUTPUT_SCORE_PER_INPUT)
        return quality * (1f - edits.toFloat() / suggestionLen)
    }

    companion object {
        val STARTERS = listOf("I", "The", "I'm")
        private val COMMON = listOf("the", "and", "I")
        private val NO_IDS = IntArray(0)

        private const val MAX_FREQ = 255

        /**
         * Scores are word frequencies (0..255); LatinIME spends [TypingCost.LANGUAGE_WEIGHT] on that whole range, so
         * one unit of typing cost is worth this many frequency points.
         */
        private const val UNITS_PER_COST = MAX_FREQ / TypingCost.LANGUAGE_WEIGHT

        /**
         * Autocorrect fires when [confidence] reaches [threshold] and the best candidate leads the next one by
         * [MIN_MARGIN] frequency points. [MIN_MARGIN] was picked on the Wikipedia misspelling list and the guard set; the
         * thresholds on two thirds of the typo sample and of the guard set, then checked on the third left out
         * (CorrectionsBenchmark).
         */
        private const val AUTOCORRECT_THRESHOLD = 0.2f
        private const val SHORT_THRESHOLD = 0.23f
        private const val SHORT_WORD = 6
        private const val CHOSEN_CAPITAL_THRESHOLD = 0.35f
        private const val MIN_MARGIN = 10
        private const val MIN_NAME_FREQ = 78

        /**
         * A word that is not a word yet may still be the start of one; LatinIME charges 0.4836 for the first
         * completion. Charging part of that lets a real correction beat a rare longer word ("teh" -> "the", not
         * "Tehran") while short prefixes still complete ("hel" -> "held", "help", "hello").
         */
        private val COMPLETION_PENALTY = Math.round(0.15f * UNITS_PER_COST)

        private const val SPLIT_THRESHOLD = 0.15f
        private val SPLIT_PENALTY = Math.round((TypingCost.SPACE_OMISSION + TypingCost.MULTI_WORD) * UNITS_PER_COST)

        /** Halves rarer than this (mostly abbreviations like "aq" or "cq") are not offered as words of a split. */
        private const val SPLIT_MIN_FREQ = 100

        /** Dictionary probes one accent search may spend; a word with many letters that take accents needs a few dozen. */
        private const val ACCENT_PROBES = 600

        private const val MAX_COMPLETIONS = 5
        private const val MAX_SCAN = 8000
        private const val EXTRA_CHAR_PENALTY = 3
        private const val TYPED_BONUS = 20
        private const val USER_SCORE_BASE = 140
        private const val WHITELIST_SCORE = 1000
        private const val CONTEXT_BONUS = 12
        private const val PERSONAL_BONUS = 40

        private val STANDALONE_I = Regex("^i('(m|ll|ve|d))?$")

        /**
         * LatinIME never autocorrects a word with a digit or with more than one capital (likely a code or acronym).
         * A capital anywhere but first ("eBay", "LaTeX") is left alone too.
         */
        private fun mayAutocorrect(typed: String): Boolean =
            typed.none { it.isDigit() } && (typed.length < 2 || typed.substring(1).none { it.isUpperCase() })

        /** "im" and "I'm", "alot" and "a lot": the same letters, only punctuation or spaces differ. */
        private fun sameLetters(key: String, fix: String): Boolean =
            fix.filter { it.isLetter() }.equals(key.filter { it.isLetter() }, ignoreCase = true)

        /**
         * "NASA", "FBI": never an autocorrect target. A word typed with more than one capital is not autocorrected at
         * all, so this only matters for words typed in lowercase or capitalised at the start of a sentence ("Omg").
         */
        private fun isAcronym(word: String): Boolean = word.count { it.isUpperCase() } > 1 && word.none { it.isLowerCase() }

        /** Match the way the user capitalised: "Teh" -> "The", "TEH" -> "THE", "teh" -> "the". */
        fun applyCase(typed: String, word: String, lang: LanguageSpec = Languages.ENGLISH): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } && typed.any { it.isLetter() } -> lang.upper(word)
            typed.isNotEmpty() && typed[0].isUpperCase() -> lang.capitalise(word)
            else -> word
        }

        /** "i" and "i'm" are always written with a capital I. */
        fun fixStandaloneI(word: String): String =
            if (STANDALONE_I.matches(word)) "I" + word.substring(1) else word
    }
}
