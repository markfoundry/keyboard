package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.Quotes

/**
 * Smart punctuation: the language's own quotes and a curly apostrophe, "--" to an em dash and "..." to an ellipsis.
 * Everything that looks words up keeps a straight apostrophe; only what goes into the field is curled.
 */
object SmartPunctuation {
    /** Replace the [delete] characters before the cursor, plus the key just typed, with [text]. Delete brings back [straight]. */
    class Edit(val delete: Int, val text: String, val straight: String)

    /** Whether [typed] is a key smart punctuation can change, so the field is only read for those. */
    fun handles(typed: String) = typed.length == 1 && typed[0] in KEYS

    /**
     * What typing [typed] after [before] (the last two characters before the cursor) should insert instead, if
     * anything. Quotes follow [quotes]; the dash and the ellipsis are the same in every language.
     */
    fun convert(typed: String, before: String, quotes: Quotes = Quotes.CURLY): Edit? = when (typed) {
        "\"" -> when (quotes) {
            Quotes.CURLY -> Edit(0, if (opens(before)) "“" else "”", typed)
            Quotes.GERMAN -> Edit(0, if (opens(before)) "„" else "“", typed)
            Quotes.FRENCH -> Edit(0, if (opens(before)) "«" else "»", typed)
            Quotes.STRAIGHT -> null
        }
        "'" -> when {
            quotes == Quotes.STRAIGHT -> null
            !opens(before) -> Edit(0, "’", typed)
            // Only English opens with a single quote that is safe to guess; elsewhere it stays as typed.
            quotes == Quotes.CURLY -> Edit(0, "‘", typed)
            else -> null
        }
        "-" -> if (before.endsWith("-")) Edit(1, "—", "--") else null
        "." -> if (before.endsWith("..")) Edit(2, "…", "...") else null
        else -> null
    }

    /** A quote opens at the start, after a space or after an opening bracket or quote; anywhere else it closes. */
    private fun opens(before: String): Boolean {
        val c = before.lastOrNull() ?: return true
        return c.isWhitespace() || c in OPENERS
    }

    fun isApostrophe(c: Char) = c == '\'' || c == '’'

    /** The form every lookup and word comparison uses. */
    fun straighten(s: String) = s.replace('’', '\'')

    /** The form a word takes in the field. */
    fun curl(s: String, quotes: Quotes = Quotes.CURLY) = if (quotes == Quotes.STRAIGHT) s else s.replace('\'', '’')

    /** [s] in the language's double quotes, for showing a word as "what you typed". */
    fun quote(s: String, quotes: Quotes = Quotes.CURLY) = when (quotes) {
        Quotes.CURLY -> "“$s”"
        Quotes.GERMAN -> "„$s“"
        Quotes.FRENCH -> "«$s»"
        Quotes.STRAIGHT -> "\"$s\""
    }

    private const val KEYS = "\"'-."
    private const val OPENERS = "([{<“‘«„—"
}
