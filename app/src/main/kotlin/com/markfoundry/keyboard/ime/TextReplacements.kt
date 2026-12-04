package com.markfoundry.keyboard.ime

import java.io.File
import java.io.IOException

/**
 * The user's shortcuts (omw -> On my way!), typed out on space or punctuation the way an autocorrection is. Kept in a
 * private file, one "shortcut<TAB>phrase" per line. A shortcut is a word the keyboard tracks, so letters and
 * apostrophes only; it matches whatever its case.
 */
class TextReplacements(private val file: File?) {
    class Entry(val shortcut: String, val phrase: String)

    private val entries = LinkedHashMap<String, Entry>()

    val all: List<Entry> get() = entries.values.toList()
    val isEmpty get() = entries.isEmpty()

    /** The phrase for a typed word, or null. */
    fun lookup(word: String): String? = entries[key(word)]?.phrase

    /** Adds a pair, or changes the phrase of a shortcut already there. Returns why it was refused, or null. */
    fun add(shortcut: String, phrase: String): String? {
        val s = shortcut.trim()
        val p = clean(phrase)
        if (s.isEmpty() || p.isEmpty()) return "Enter a shortcut and a phrase."
        if (!s[0].isLetter() || !s.all { it.isLetter() || SmartPunctuation.isApostrophe(it) }) return "A shortcut can only use letters."
        if (s.length > MAX_SHORTCUT) return "A shortcut can be at most $MAX_SHORTCUT letters."
        val k = key(s)
        if (k !in entries && entries.size >= MAX_ENTRIES) return "You can keep up to $MAX_ENTRIES shortcuts."
        entries[k] = Entry(s, p)
        return null
    }

    fun remove(shortcut: String) { entries.remove(key(shortcut)) }

    fun load() {
        entries.clear()
        val f = file ?: return
        if (!f.exists()) return
        try {
            f.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) add(line.substring(0, tab), line.substring(tab + 1))
            }
        } catch (_: Exception) { /* an unreadable file leaves what was read so far */ }
    }

    /** Written to a side file first, so a crash mid-write never leaves half a list. */
    fun save() {
        val f = file ?: return
        val tmp = File(f.path + ".tmp")
        try {
            tmp.writeText(entries.values.joinToString("") { "${it.shortcut}\t${it.phrase}\n" })
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: IOException) {
            tmp.delete() // a full disk: the list stays as it was on disk, and the app (and keyboard) stay up
        }
    }

    private fun key(word: String) = SmartPunctuation.straighten(word).lowercase()

    private fun clean(phrase: String) = phrase.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_PHRASE)

    companion object {
        const val FILE_NAME = "text_replacements.tsv"
        const val MAX_ENTRIES = 100
        const val MAX_SHORTCUT = 32
        const val MAX_PHRASE = 500
    }
}
