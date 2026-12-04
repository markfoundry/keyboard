package com.markfoundry.keyboard.ime

/**
 * iPhone-style smart punctuation: curly quotes and apostrophes, "--" to an em dash and "..." to an ellipsis.
 * Everything that looks words up keeps a straight apostrophe; only what goes into the field is curled.
 */
object SmartPunctuation {
    /** Replace the [delete] characters before the cursor, plus the key just typed, with [text]. Delete brings back [straight]. */
    class Edit(val delete: Int, val text: String, val straight: String)

    /** Whether [typed] is a key smart punctuation can change, so the field is only read for those. */
    fun handles(typed: String) = typed.length == 1 && typed[0] in KEYS

    /** What typing [typed] after [before] (the last two characters before the cursor) should insert instead, if anything. */
    fun convert(typed: String, before: String): Edit? = when (typed) {
        "\"" -> Edit(0, if (opens(before)) "“" else "”", typed)
        "'" -> Edit(0, if (opens(before)) "‘" else "’", typed)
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
    fun curl(s: String) = s.replace('\'', '’')

    private const val KEYS = "\"'-."
    private const val OPENERS = "([{<“‘«—"
}
