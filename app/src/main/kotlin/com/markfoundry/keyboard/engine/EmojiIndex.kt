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

    /** Best matches first. Every word typed must match the start of a name word or keyword. */
    fun search(query: String, limit: Int = 12): List<Emoji> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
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
            scored += (score * 100_000 - order) to e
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
    }
}
