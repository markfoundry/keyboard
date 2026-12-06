package com.markfoundry.keyboard.engine

import java.io.File
import java.io.IOException

/**
 * What the keyboard learned from the user: words the dictionary does not know, and which word the user writes after
 * which. A word is saved the first time it is typed but only becomes "known" (suggested, not corrected away) after it
 * was typed twice, so a one-off typo is never offered; a pair is saved at its first use too and counts once it was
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

    /**
     * Counts one more use of [key]. It is written to the file from the first use, and offered as a word from
     * [KNOWN_AT]. Anything that is not a word (see [isWord]: letters and apostrophes, at most 64) is ignored, so what
     * is on disk is exactly what [load] would take back.
     */
    @Synchronized
    fun learn(key: String, weight: Int = 1) {
        if (!isWord(key)) return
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

    /**
     * Takes in everything [other] learned: for a word or pair both know, the larger count and the later use. Used
     * once, to fold a second file of the same language into this one; [other] must not be in use elsewhere.
     */
    @Synchronized
    fun mergeFrom(other: UserWords) {
        clock = maxOf(clock, other.clock)
        fun take(into: HashMap<String, Entry>, key: String, e: Entry): Boolean {
            val mine = into[key]
            if (mine == null) { into[key] = Entry(e.count, e.last); return true }
            mine.count = maxOf(mine.count, e.count)
            mine.last = maxOf(mine.last, e.last)
            return false
        }
        for ((k, e) in other.counts) take(counts, k, e)
        for ((prev, m) in other.pairs) for ((k, e) in m) if (take(pairs.getOrPut(prev) { HashMap() }, k, e)) pairTotal++
        dirty = true
        version++
    }

    /** Writes what changed. False when it could not be written (it stays in memory, and the next save tries again). */
    @Synchronized
    fun save(): Boolean {
        if (!dirty) return true
        clock++
        decay()
        val f = file ?: return true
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
        return !dirty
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

/**
 * The learned words of every language, one file per language in [dir] (`user_words_<id>.txt`), so typing German
 * never teaches the English keyboard anything. A language's words are read the first time they are asked for.
 *
 * Before languages there was a single `user_words.txt`. It becomes the English file the first time anything is asked
 * for: by a rename, which either happens whole or not at all, so nothing in it can be lost. Should both files exist
 * (an older build of the keyboard ran again and wrote the old one), the old one is merged into the English one and
 * only removed once the merged file is safely written.
 *
 * [rename] is how a file is moved; tests replace it to play a file system that refuses.
 */
class UserWordStore(private val dir: File?, private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }) {
    private val loaded = HashMap<String, UserWords>()
    private var migrated = false
    /** The old file could not be moved: English goes on using it where it is, and the move is tried again next time. */
    private var englishStaysInOldFile = false

    /** The words of the language [id], read from disk on first use: call from a thread that may read files. */
    @Synchronized
    fun of(id: String): UserWords {
        migrate()
        return loaded.getOrPut(id) { UserWords(dir?.let { File(it, fileFor(id)) }).also { it.load() } }
    }

    /** Writes whatever changed, in every language that was used. */
    fun save() = snapshot().forEach { it.save() }

    /** "Forget learned words": every language, also the ones not used since the keyboard started. */
    @Synchronized
    fun clear() {
        migrate()
        loaded.values.forEach { it.clear() }
        // Also what an interrupted save left behind: a half-written copy still holds the words that were to be forgotten.
        val files = dir?.listFiles { f -> f.name.startsWith(STEM) && (f.name.endsWith(SUFFIX) || f.name.endsWith("$SUFFIX.tmp")) } ?: return
        val kept = loaded.keys.mapTo(HashSet()) { fileFor(it) }
        for (f in files) if (f.name !in kept) f.delete()
    }

    @Synchronized
    private fun snapshot(): List<UserWords> = loaded.values.toList()

    private fun fileFor(id: String) = if (id == Languages.ENGLISH_ID && englishStaysInOldFile) LEGACY_FILE else fileName(id)

    /** Call with the lock held. */
    private fun migrate() {
        if (migrated) return
        migrated = true
        val old = dir?.let { File(it, LEGACY_FILE) }?.takeIf { it.exists() } ?: return
        val english = File(dir, fileName(Languages.ENGLISH_ID))
        if (english.exists()) {
            // Both hold words. Nothing is thrown away: the old file goes only after the merged one is on disk.
            val merged = UserWords(english).also { it.load() }
            merged.mergeFrom(UserWords(old).also { it.load() })
            loaded[Languages.ENGLISH_ID] = merged
            if (merged.save()) old.delete()
            return
        }
        if (rename(old, english)) return
        // Some file systems refuse the rename. Copy under another name first, so a half-written English file never exists.
        val tmp = File(dir, english.name + ".tmp")
        try {
            old.copyTo(tmp, overwrite = true)
            if (rename(tmp, english)) { old.delete(); return }
        } catch (_: IOException) { /* the old file is still whole */ }
        tmp.delete()
        englishStaysInOldFile = true
    }

    companion object {
        const val LEGACY_FILE = "user_words.txt"
        private const val STEM = "user_words"
        private const val PREFIX = "${STEM}_"
        private const val SUFFIX = ".txt"

        fun fileName(id: String) = "$PREFIX$id$SUFFIX"
    }
}
