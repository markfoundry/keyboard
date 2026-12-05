package com.markfoundry.keyboard.engine

import java.io.File
import java.io.IOException

/**
 * What the keyboard learned from the user: words the dictionary does not know, and which word the user writes after
 * which. A word becomes "known" after it was typed twice, so a one-off typo never sticks; a pair counts once it was
 * seen twice. Stored in app-private storage only and never leaves the device.
 *
 * Nothing is kept forever. The clock is the number of saves that had something to write (about one per typing
 * session, never wall time): every [DECAY_EVERY] of them, whatever was not used since loses half its count, and at 0
 * it is forgotten. A typo learned twice stops being a word after one such period and is gone after two; a word in
 * regular use keeps its count topped up. Past [MAX_WORDS] words or [MAX_PAIRS] pairs the least used go first.
 *
 * File: a "#v2" header line with the clock, then one line per word ("word TAB count TAB last-used") and per pair
 * ("prev SPACE word TAB count TAB last-used"). A first-version file ("word TAB count") loads as if just used.
 */
class UserWords(private val file: File?) {
    private class Entry(var count: Int, var last: Int)

    private val counts = HashMap<String, Entry>()
    private val pairs = HashMap<String, HashMap<String, Entry>>()
    private var pairTotal = 0
    private var clock = 0
    private var dirty = false

    /** Changes whenever the set of known words may have changed, so callers can cache [known]. */
    @Volatile var version = 0
        private set

    @Synchronized
    fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            f.forEachLine { line ->
                if (line.startsWith(HEADER)) {
                    line.substringAfter('\t', "").toIntOrNull()?.let { if (it >= 0) clock = it }
                    return@forEachLine
                }
                val parts = line.split('\t')
                val key = parts[0]
                val n = parts.getOrNull(1)?.toIntOrNull() ?: return@forEachLine
                if (n <= 0) return@forEachLine
                val last = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(0, clock) ?: clock
                val space = key.indexOf(' ')
                if (space < 0) {
                    if (isWord(key)) counts[key] = Entry(n, last)
                } else {
                    val prev = key.substring(0, space)
                    val word = key.substring(space + 1)
                    if (isWord(prev) && isWord(word) && pairs.getOrPut(prev) { HashMap() }.put(word, Entry(n, last)) == null) {
                        pairTotal++
                    }
                }
            }
        } catch (_: IOException) { /* an unreadable file leaves what was read so far */ }
        version++
    }

    @Synchronized
    fun isKnown(key: String): Boolean = (counts[key]?.count ?: 0) >= KNOWN_AT

    @Synchronized
    fun count(key: String): Int = counts[key]?.count ?: 0

    @Synchronized
    fun learn(key: String, weight: Int = 1) {
        if (key.isEmpty() || key.any { it.isWhitespace() }) return // would break the file
        val e = counts.getOrPut(key) { Entry(0, clock) }
        e.count = (e.count + weight).coerceAtMost(MAX_COUNT)
        e.last = clock
        dirty = true
        version++
        if (counts.size > MAX_WORDS) evictWords()
    }

    /**
     * Called for every committed word with the word before it ("" at the start of a field), so personal word pairs
     * can be learned. Both are lowercased; anything that is not a word (digits, symbols, spaces) is ignored.
     * A known learned word that is committed counts as used, so a name typed every day never decays; one that is not
     * known yet is left alone, so a typo still needs two [learn]s.
     */
    @Synchronized
    fun noteNext(prev: String, word: String) {
        val w = word.lowercase()
        if (!isWord(w)) return
        counts[w]?.takeIf { it.count >= KNOWN_AT }?.let {
            it.count = (it.count + 1).coerceAtMost(MAX_COUNT)
            it.last = clock
            dirty = true
        }
        val p = prev.lowercase()
        if (!isWord(p)) return
        val m = pairs.getOrPut(p) { HashMap() }
        val e = m[w] ?: Entry(0, clock).also { m[w] = it; pairTotal++ }
        e.count = (e.count + 1).coerceAtMost(MAX_COUNT)
        e.last = clock
        dirty = true
        if (pairTotal > MAX_PAIRS) evictPairs()
    }

    /** How often the user wrote [word] right after [prev] (both lowercase). */
    @Synchronized
    fun pairCount(prev: String, word: String): Int = pairs[prev]?.get(word)?.count ?: 0

    /** Words the user wrote after [prev] at least [PAIR_KNOWN_AT] times, most used first. */
    @Synchronized
    fun followers(prev: String, limit: Int = 3): List<String> {
        val m = pairs[prev] ?: return emptyList()
        return m.entries.asSequence()
            .filter { it.value.count >= PAIR_KNOWN_AT }
            .sortedWith(compareByDescending<Map.Entry<String, Entry>> { it.value.count }.thenByDescending { it.value.last }.thenBy { it.key })
            .take(limit)
            .map { it.key }
            .toList()
    }

    /** Drops [key] as a learned word, with every pair it is part of. */
    @Synchronized
    fun forget(key: String) = forgetAll(setOf(key))

    private fun forgetAll(keys: Set<String>) {
        if (keys.isEmpty()) return
        var changed = false
        for (k in keys) if (counts.remove(k) != null) changed = true
        val it = pairs.entries.iterator()
        while (it.hasNext()) {
            val (prev, m) = it.next()
            val before = m.size
            if (prev in keys) m.clear() else m.keys.removeAll(keys)
            pairTotal -= before - m.size
            if (m.size != before) changed = true
            if (m.isEmpty()) it.remove()
        }
        if (changed) { dirty = true; version++ }
    }

    /** Known words that start with [prefix] (the prefix itself excluded), most used first. */
    @Synchronized
    fun withPrefix(prefix: String, limit: Int): List<Pair<String, Int>> =
        counts.entries.asSequence()
            .filter { it.value.count >= KNOWN_AT && it.key.length > prefix.length && it.key.startsWith(prefix) }
            .sortedByDescending { it.value.count }
            .take(limit)
            .map { it.key to it.value.count }
            .toList()

    /** Every known word with its count. */
    @Synchronized
    fun known(): List<Pair<String, Int>> = counts.entries.filter { it.value.count >= KNOWN_AT }.map { it.key to it.value.count }

    @Synchronized
    fun save() {
        if (!dirty) return
        clock++
        decay()
        val f = file ?: return
        val tmp = File(f.parentFile, f.name + ".tmp")
        // A full disk must not take the keyboard down (this runs on the worker thread): the words stay in memory and
        // the next save tries again.
        try {
            tmp.bufferedWriter().use { w ->
                w.write("$HEADER\t$clock\n")
                counts.forEach { (k, e) -> w.write("$k\t${e.count}\t${e.last}\n") }
                pairs.forEach { (p, m) -> m.forEach { (k, e) -> w.write("$p $k\t${e.count}\t${e.last}\n") } }
            }
            if (tmp.renameTo(f)) dirty = false
        } catch (_: IOException) {
            tmp.delete()
        }
    }

    @Synchronized
    fun clear() {
        counts.clear()
        pairs.clear()
        pairTotal = 0
        dirty = true
        version++
        save()
    }

    /** Halves whatever was not used for a whole [DECAY_EVERY] saves (once per period missed); forgets what reaches 0. */
    private fun decay() {
        fun age(e: Entry): Boolean {
            val periods = (clock - e.last) / DECAY_EVERY
            if (periods <= 0) return false
            e.count = if (periods >= 31) 0 else e.count shr periods
            e.last += periods * DECAY_EVERY
            return e.count == 0
        }
        forgetAll(counts.entries.filter { age(it.value) }.mapTo(HashSet()) { it.key })
        for (m in pairs.values) {
            val it = m.values.iterator()
            while (it.hasNext()) if (age(it.next())) { it.remove(); pairTotal-- }
        }
        pairs.values.removeAll { it.isEmpty() }
    }

    /** Forgets the least used tenth of the words, least recently used first among equals. */
    private fun evictWords() {
        forgetAll(counts.entries.sortedWith(compareBy<Map.Entry<String, Entry>> { it.value.count }.thenBy { it.value.last })
            .take(counts.size - MAX_WORDS + MAX_WORDS / 10).mapTo(HashSet()) { it.key })
    }

    private fun evictPairs() {
        val all = pairs.flatMap { (p, m) -> m.map { (w, e) -> Triple(p, w, e) } }
            .sortedWith(compareBy<Triple<String, String, Entry>> { it.third.count }.thenBy { it.third.last })
        for ((p, w, _) in all.take(pairTotal - MAX_PAIRS + MAX_PAIRS / 10)) {
            if (pairs[p]?.remove(w) != null) pairTotal--
        }
        pairs.values.removeAll { it.isEmpty() }
    }

    companion object {
        const val KNOWN_AT = 2
        const val PAIR_KNOWN_AT = 2
        const val MAX_WORDS = 5000
        const val MAX_PAIRS = 10000

        /** Saves with something to write between two halvings of an unused count. */
        const val DECAY_EVERY = 300

        private const val MAX_COUNT = 1_000_000
        private const val HEADER = "#v2"

        /** Letters and apostrophes, at most 64: what the keyboard learns as a word or a pair. */
        private fun isWord(s: String): Boolean =
            s.isNotEmpty() && s.length <= 64 && s.all { it.isLetter() || it == '\'' } && s.any { it.isLetter() }
    }
}
