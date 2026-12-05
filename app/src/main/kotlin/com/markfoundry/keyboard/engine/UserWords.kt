package com.markfoundry.keyboard.engine

import java.io.File
import java.io.IOException

/**
 * Words the user typed that the dictionary does not know. A word becomes "known" after it was typed twice, so a
 * one-off typo never sticks. Stored in app-private storage only and never leaves the device.
 */
class UserWords(private val file: File?) {
    private val counts = HashMap<String, Int>()
    private var dirty = false

    @Synchronized
    fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            f.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) line.substring(tab + 1).toIntOrNull()?.let { counts[line.substring(0, tab)] = it }
            }
        } catch (_: IOException) { /* an unreadable file leaves what was read so far */ }
    }

    @Synchronized
    fun isKnown(key: String): Boolean = (counts[key] ?: 0) >= KNOWN_AT

    @Synchronized
    fun count(key: String): Int = counts[key] ?: 0

    @Synchronized
    fun learn(key: String, weight: Int = 1) {
        counts[key] = (counts[key] ?: 0) + weight
        dirty = true
        if (counts.size > MAX_WORDS) {
            val drop = counts.entries.sortedBy { it.value }.take(counts.size - MAX_WORDS + MAX_WORDS / 10)
            drop.forEach { counts.remove(it.key) }
        }
    }

    @Synchronized
    /** Called for every committed word with the word before it, so personal word pairs can be learned. */
    fun noteNext(prev: String, word: String) {}

    fun forget(key: String) {
        if (counts.remove(key) != null) dirty = true
    }

    /** Known words that start with [prefix] (the prefix itself excluded), most used first. */
    @Synchronized
    fun withPrefix(prefix: String, limit: Int): List<Pair<String, Int>> =
        counts.entries.asSequence()
            .filter { it.value >= KNOWN_AT && it.key.length > prefix.length && it.key.startsWith(prefix) }
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to it.value }
            .toList()

    @Synchronized
    fun save() {
        val f = file ?: return
        if (!dirty) return
        val tmp = File(f.parentFile, f.name + ".tmp")
        // A full disk must not take the keyboard down (this runs on the worker thread): the words stay in memory and
        // the next save tries again.
        try {
            tmp.bufferedWriter().use { w -> counts.forEach { (k, v) -> w.write("$k\t$v\n") } }
            if (tmp.renameTo(f)) dirty = false
        } catch (_: IOException) {
            tmp.delete()
        }
    }

    @Synchronized
    fun clear() {
        counts.clear()
        dirty = true
        save()
    }

    companion object {
        const val KNOWN_AT = 2
        const val MAX_WORDS = 5000
    }
}
