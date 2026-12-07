package com.markfoundry.keyboard.engine

class Emoji(
    val char: String,
    val name: String,
    keywords: String,
    /** Light to dark skin tone forms, or empty when the emoji has none. */
    val variants: List<String>,
) {
    private val lowerName = name.lowercase()
    internal val nameWords: List<String> = lowerName.split(' ', '-', ':', ',').filter { it.isNotEmpty() }
    internal val keywordWords: List<String> =
        keywords.lowercase().split('|', ' ').filter { it.isNotEmpty() && it !in nameWords }
    internal fun nameLower() = lowerName
}

/** The emoji page's data: eight groups in keyboard order, plus search by name and keyword. */
class EmojiIndex(val groups: List<List<Emoji>>) {
    private val all = groups.flatten()
    private val byName: Map<String, Emoji> = HashMap<String, Emoji>().also { m -> for (e in all) m.putIfAbsent(e.nameLower(), e) }
    private val suggestions: Map<String, Emoji> = buildSuggestions()

    /**
     * The emoji a typed word names ("pizza", "love", "cats"), or null. The bar offers it while the word is typed. Only
     * whole words count, so a word that merely starts like a name never does.
     */
    fun forWord(raw: String): Emoji? {
        val w = raw.lowercase().trim('\'')
        if (w.length < 2) return null
        suggestions[w]?.let { return it }
        if (w.length > 3 && w.endsWith("s")) suggestions[w.dropLast(1)]?.let { return it }
        if (w.length > 4 && w.endsWith("es")) return suggestions[w.dropLast(2)]
        return null
    }

    private fun buildSuggestions(): Map<String, Emoji> {
        val map = HashMap<String, Emoji>()
        for ((word, name) in EmojiWords.CURATED) byName[name]?.let { map[word] = it }
        fun plain(w: String) = w.length >= 3 && w.all { it in 'a'..'z' } && w !in EmojiWords.STOP
        // A bare name first ("pizza"), so "dog" is the dog and only then the dog's face; flags come last.
        for ((g, list) in groups.withIndex()) {
            if (g == SYMBOLS || g == FLAGS) continue
            for (e in list) if (EmojiWords.NOISY_NAME_PARTS.none { e.nameLower().contains(it) } && plain(e.nameLower())) map.putIfAbsent(e.nameLower(), e)
        }
        for ((g, list) in groups.withIndex()) {
            if (g == SYMBOLS) continue
            for (e in list) {
                val n = e.nameLower()
                val key = if (g == FLAGS) n.removePrefix("flag: ") else if (n.endsWith(" face")) n.dropLast(5) else continue
                if (plain(key)) map.putIfAbsent(key, e)
            }
        }
        return map
    }

    /**
     * Best matches first. Every word typed must match the start of a name word or keyword; when nothing does, plural
     * words are tried again as singular ("cats" finds the cat).
     */
    fun search(query: String, limit: Int = 12): List<Emoji> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val found = rank(q, limit)
        if (found.isNotEmpty()) return found
        val singular = q.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { if (it.length > 3 && it.endsWith("s")) it.dropLast(1) else it }
        return if (singular != q) rank(singular, limit) else found
    }

    /** The emoji a finished shortcode ("fire", "thumbs_up", "lol") names exactly: a chat alias or a whole emoji name. */
    fun exact(raw: String): Emoji? {
        val q = shortcodeText(raw)
        return EmojiAliases.NAMES[q]?.let(byName::get) ?: byName[q]
    }

    /** What a shortcode still being typed (":smi") offers: its exact emoji first, then the usual best matches. */
    fun shortcode(raw: String, limit: Int): List<Emoji> {
        val q = shortcodeText(raw)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Emoji>()
        exact(q)?.let { out += it }
        for (e in search(q, limit)) if (out.size < limit && e !in out) out += e
        return out
    }

    /** "_" stands for a space in a shortcode (":thumbs_up"). */
    private fun shortcodeText(raw: String) = raw.lowercase().replace('_', ' ').trim()

    private fun rank(q: String, limit: Int): List<Emoji> {
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        val scored = ArrayList<Pair<Int, Emoji>>()
        for ((order, e) in all.withIndex()) {
            var score = 0
            var ok = true
            for (t in tokens) {
                score += when {
                    e.nameWords.any { it == t } -> 80
                    e.nameWords.any { it.startsWith(t) } -> 60
                    e.keywordWords.any { it == t } -> 40
                    e.keywordWords.any { it.startsWith(t) } -> 20
                    else -> { ok = false; 0 }
                }
                if (!ok) break
            }
            if (!ok) continue
            val name = e.nameLower()
            if (name == q) score += 200 else if (name.startsWith(q)) score += 100
            // Equal scores: the shorter name first ("cat face" before "cat face with tears of joy"), then keyboard order.
            scored += (score * 100_000 - name.length * 2_000 - order) to e
        }
        scored.sortByDescending { it.first }
        return scored.take(limit).map { it.second }
    }

    companion object {
        /** Lines are `group \t emoji \t name \t keywords \t variants` (see tools/build_emoji.py). */
        fun parse(lines: Sequence<String>, supported: (String) -> Boolean): EmojiIndex {
            val groups = List(GROUP_COUNT) { ArrayList<Emoji>() }
            for (line in lines) {
                val f = line.split('\t')
                if (f.size < 5) continue
                val g = f[0].toIntOrNull() ?: continue
                if (g !in 0 until GROUP_COUNT || !supported(f[1])) continue
                val variants = f[4].split(' ').filter { it.isNotEmpty() }
                groups[g] += Emoji(f[1], f[2], f[3], if (variants.all(supported)) variants else emptyList())
            }
            return EmojiIndex(groups)
        }

        const val GROUP_COUNT = 8
        private const val SYMBOLS = 6
        private const val FLAGS = 7
    }
}
