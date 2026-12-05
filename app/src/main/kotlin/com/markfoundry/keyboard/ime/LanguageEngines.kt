package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.Language
import java.util.EnumMap
import java.util.EnumSet

/**
 * The word engine of each typing language. An engine is built the first time its language is asked for, on the
 * loader thread handed in as [runBuild], and then kept: switching back and forth is instant after that, and nothing
 * is read from disk twice. While a language is still being built the one before it keeps answering.
 *
 * Any thread may call in. [active] is what lookups should use right now. [onActive] is called, on whichever thread
 * made the change, every time [active] becomes a different engine.
 *
 * A language whose data cannot be loaded falls back to English without changing what the user asked for.
 */
class LanguageEngines<E : Any>(
    private val build: (Language) -> E,
    private val runBuild: (() -> Unit) -> Unit,
    private val onActive: () -> Unit,
    private val onFailure: (Language, Exception) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private val built = EnumMap<Language, E>(Language::class.java)
    private val building = EnumSet.noneOf(Language::class.java)
    private val broken = EnumSet.noneOf(Language::class.java)
    private var wanted = Language.ENGLISH

    @Volatile var active: E? = null
        private set

    /** The language the user last asked for, whether or not its engine is ready (or could be loaded at all). */
    val language: Language get() = synchronized(lock) { wanted }

    /** Type in [lang] from now on: at once if its engine exists, otherwise as soon as it has been built. */
    fun use(lang: Language) {
        var changed = false
        var toBuild: Language? = null
        synchronized(lock) {
            wanted = lang
            val target = if (lang in broken) Language.ENGLISH else lang
            val engine = built[target]
            if (engine != null) changed = activate(engine)
            else if (building.add(target)) toBuild = target
        }
        if (changed) onActive()
        toBuild?.let { start(it) }
    }

    private fun start(lang: Language) = runBuild { buildNow(lang) }

    private fun buildNow(lang: Language) {
        val engine = try { build(lang) } catch (e: Exception) { failed(lang, e); return }
        var changed = false
        synchronized(lock) {
            built[lang] = engine
            building.remove(lang)
            // Still the one the user wants (or stands in for it)? Otherwise it is simply ready for next time.
            val target = if (wanted in broken) Language.ENGLISH else wanted
            if (target == lang) changed = activate(engine)
        }
        if (changed) onActive()
    }

    private fun failed(lang: Language, e: Exception) {
        onFailure(lang, e)
        var changed = false
        var toBuild: Language? = null
        synchronized(lock) {
            building.remove(lang)
            // English has nothing to fall back to; it is simply tried again the next time it is asked for.
            if (lang != Language.ENGLISH) {
                broken.add(lang)
                if (wanted == lang) {
                    val english = built[Language.ENGLISH]
                    if (english != null) changed = activate(english)
                    else if (building.add(Language.ENGLISH)) toBuild = Language.ENGLISH
                }
            }
        }
        if (changed) onActive()
        toBuild?.let { start(it) }
    }

    /** Call with [lock] held. */
    private fun activate(engine: E): Boolean {
        if (active === engine) return false
        active = engine
        return true
    }

    companion object {
        /**
         * The words the suggestion bar falls back on when it has nothing better, per language; null keeps the
         * engine's English ones.
         */
        fun padding(lang: Language): List<String>? = when (lang) {
            Language.HINGLISH -> listOf("hai", "main", "aap")
            Language.ENGLISH -> null
        }
    }
}
