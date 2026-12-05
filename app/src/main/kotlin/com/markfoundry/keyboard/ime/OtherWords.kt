package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.LanguageSpec
import java.util.concurrent.ConcurrentHashMap

/**
 * The word lists of the languages the user has switched on, so that someone who writes in two languages is not
 * corrected in one for a word of the other. Only the word lists are held here, about a megabyte per language; a
 * whole engine is over ten times that and is never kept alive from here. A lookup is a binary search per language:
 * cheap enough for every key.
 *
 * Any thread may call in. A language whose list is not loaded yet simply does not vouch for anything.
 */
class OtherWords {
    private val lists = ConcurrentHashMap<String, Dictionary>()
    @Volatile private var enabled: List<LanguageSpec> = emptyList()

    /** The languages switched on; the lists of any other are let go. */
    fun enable(languages: List<LanguageSpec>) {
        enabled = languages
        lists.keys.retainAll(languages.mapTo(HashSet()) { it.id })
    }

    fun add(lang: LanguageSpec, words: Dictionary) {
        if (enabled.any { it.id == lang.id }) lists[lang.id] = words
    }

    fun get(lang: LanguageSpec): Dictionary? = lists[lang.id]

    /** Switched-on languages whose list has not been added yet. */
    fun missing(): List<LanguageSpec> = enabled.filter { !lists.containsKey(it.id) }

    /**
     * Whether [key] (lowercase) is a word of a switched-on language other than [active]. A language whose list
     * mixes English in (Hinglish) vouches for nothing: it is the mode for writing both at once, and its Hindi words
     * are spelled so freely that most English slips would pass as one.
     */
    fun knows(active: LanguageSpec, key: String): Boolean {
        for (lang in enabled) {
            if (lang.id == active.id || lang.mixesEnglish) continue
            val list = lists[lang.id] ?: continue
            if (list.indexOf(key) >= 0) return true
        }
        return false
    }
}
