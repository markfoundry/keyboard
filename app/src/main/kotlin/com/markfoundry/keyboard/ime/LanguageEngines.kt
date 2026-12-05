package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages

/**
 * The word engine of each typing language. An engine is built the first time its language is asked for, on the
 * loader thread handed in as [runBuild], and then kept: switching back and forth is instant after that, and nothing
 * is read from disk twice. While a language is still being built the one before it keeps answering.
 *
 * Any thread may call in. [active] is what lookups should use right now. [onActive] is called, on whichever thread
 * made the change, every time [active] becomes a different engine.
 *
 * A language whose data cannot be loaded falls back to English without changing what the user asked for.
 *
 * An engine is the biggest thing the keyboard holds in memory, so only the languages named in the last [keep] stay
 * built; with no [keep] yet, every language that was used does.
 */
class LanguageEngines<E : Any>(
    private val build: (LanguageSpec) -> E,
    private val runBuild: (() -> Unit) -> Unit,
    private val onActive: () -> Unit,
    private val onFailure: (LanguageSpec, Exception) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private val built = HashMap<String, E>()
    private val building = HashSet<String>()
    private val broken = HashSet<String>()
    private var kept: Set<String>? = null
    private var wanted = Languages.ENGLISH

    @Volatile var active: E? = null
        private set

    /** The language the user last asked for, whether or not its engine is ready (or could be loaded at all). */
    val language: LanguageSpec get() = synchronized(lock) { wanted }

    /** How many engines are held right now. */
    val builtCount: Int get() = synchronized(lock) { built.size }

    /** Type in [lang] from now on: at once if its engine exists, otherwise as soon as it has been built. */
    fun use(lang: LanguageSpec) {
        var changed = false
        var toBuild: LanguageSpec? = null
        synchronized(lock) {
            wanted = lang
            val target = target()
            val engine = built[target.id]
            if (engine != null) changed = activate(engine)
            else if (building.add(target.id)) toBuild = target
        }
        if (changed) onActive()
        toBuild?.let { start(it) }
    }

    /**
     * The languages the user has switched on, as ids. Engines of any other language are let go, except the one that
     * is answering right now; a language that failed to load gets another chance once it is switched on again.
     */
    fun keep(ids: Set<String>) {
        synchronized(lock) {
            kept = ids
            broken.retainAll(ids)
            drop()
        }
    }

    /** Call with [lock] held. The engine in use, and the one about to be, always stay. */
    private fun drop() {
        val ids = kept ?: return
        val current = active
        val target = target().id
        built.entries.removeAll { (id, engine) -> id !in ids && id != target && engine !== current }
    }

    /** Call with [lock] held. The language that answers for the one the user wants. */
    private fun target(): LanguageSpec = if (wanted.id in broken) Languages.ENGLISH else wanted

    private fun start(lang: LanguageSpec) = runBuild { buildNow(lang) }

    private fun buildNow(lang: LanguageSpec) {
        val engine = try { build(lang) } catch (e: Exception) { failed(lang, e); return }
        var changed = false
        synchronized(lock) {
            built[lang.id] = engine
            building.remove(lang.id)
            // Still the one the user wants (or stands in for it)? Otherwise it is simply ready for next time.
            if (target().id == lang.id) changed = activate(engine)
            drop()
        }
        if (changed) onActive()
    }

    private fun failed(lang: LanguageSpec, e: Exception) {
        onFailure(lang, e)
        var changed = false
        var toBuild: LanguageSpec? = null
        synchronized(lock) {
            building.remove(lang.id)
            // English has nothing to fall back to; it is simply tried again the next time it is asked for.
            if (lang.id != Languages.ENGLISH_ID) {
                broken.add(lang.id)
                if (wanted.id == lang.id) {
                    val english = built[Languages.ENGLISH_ID]
                    if (english != null) changed = activate(english)
                    else if (building.add(Languages.ENGLISH_ID)) toBuild = Languages.ENGLISH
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
        drop()
        return true
    }
}
