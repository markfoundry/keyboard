package com.markfoundry.keyboard.ui

/**
 * What a screen reader is told about the keyboard: one virtual node per key, suggestion and bar button, with ids that
 * encode where it is, and the words spoken for it. Plain functions so the rules can be tested.
 */
object KeyA11y {
    /** Keys are numbered by row and column; columns never reach this many. */
    private const val STRIDE = 32
    const val SUGGESTION0 = 200
    const val BAR_RETURN = 210
    const val CLIP = 211
    const val BAR_MIC = 213
    const val SEARCH_PILL = 212

    /** Screen readers treat nodes of this class as keyboard keys. */
    const val KEY_CLASS = "android.inputmethodservice.Keyboard\$Key"

    fun keyId(row: Int, col: Int): Int = 1 + row * STRIDE + col
    fun isKey(id: Int): Boolean = id in 1 until SUGGESTION0
    fun rowOf(id: Int): Int = (id - 1) / STRIDE
    fun colOf(id: Int): Int = (id - 1) % STRIDE
    fun isSuggestion(id: Int): Boolean = id in SUGGESTION0..SUGGESTION0 + 2

    private val SYMBOLS = mapOf(
        "." to "period", "," to "comma", "?" to "question mark", "!" to "exclamation mark", "'" to "apostrophe",
        "\"" to "quote", "-" to "dash", "/" to "slash", "\\" to "backslash", ":" to "colon", ";" to "semicolon",
        "(" to "left parenthesis", ")" to "right parenthesis", "[" to "left bracket", "]" to "right bracket",
        "{" to "left brace", "}" to "right brace", "<" to "less than", ">" to "greater than", "$" to "dollar",
        "&" to "ampersand", "@" to "at", "#" to "hash", "%" to "percent", "^" to "caret", "*" to "star", "+" to "plus",
        "=" to "equals", "_" to "underscore", "|" to "vertical bar", "~" to "tilde", "€" to "euro", "£" to "pound",
        "¥" to "yen", "•" to "bullet",
    )

    /**
     * The words for a key: letters with the shift state, named symbols, and what each special key does. [language] is
     * the one being typed when the globe switches between several, otherwise null.
     */
    fun describe(kind: KeyKind, label: String, shift: Int, returnLabel: String, language: String? = null): String = when (kind) {
        KeyKind.CHAR -> when {
            label.length == 1 && label[0].isLetter() -> if (shift != Shift.OFF) "capital ${label.uppercase()}" else label
            else -> SYMBOLS[label] ?: label
        }
        KeyKind.SHIFT -> when (shift) {
            Shift.OFF -> "shift"
            Shift.ONCE -> "shift, on"
            else -> "caps lock, on"
        }
        KeyKind.DELETE -> "delete"
        KeyKind.SPACE -> if (language != null) "space, $language" else "space"
        KeyKind.RETURN -> returnLabel
        KeyKind.GLOBE -> if (language != null) "next language" else "next keyboard"
        KeyKind.EMOJI -> "emoji"
        KeyKind.TAB -> label
        KeyKind.MODE_NUM -> "numbers"
        KeyKind.MODE_ABC -> "letters"
        KeyKind.MODE_SYM -> "symbols"
        KeyKind.SPACER -> ""
    }
}
