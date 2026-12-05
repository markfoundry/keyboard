package com.markfoundry.keyboard.ui

import android.view.accessibility.AccessibilityNodeInfo
import com.markfoundry.keyboard.R
import com.markfoundry.keyboard.engine.ClipboardHistory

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

    /**
     * The clipboard page: its title and empty message (words, no buttons), Clear, then three nodes for each clip (its row,
     * its pin and its delete), in the range from 300, clear of the keys (1-199) and the bar (200-213).
     */
    const val CLIP_TITLE = 300
    const val CLIP_EMPTY = 301
    const val CLIP_CLEAR = 302
    private const val CLIP_ROW0 = 303
    const val MAX_CLIP_ROWS = ClipboardHistory.MAX_ITEMS + ClipboardHistory.MAX_PINS

    fun clipNodeId(row: Int, part: Int): Int = CLIP_ROW0 + 3 * row + (part - ClipboardPage.BODY)
    fun isClipNode(id: Int): Boolean = id in CLIP_TITLE until CLIP_ROW0 + 3 * MAX_CLIP_ROWS
    fun isClipText(id: Int): Boolean = id == CLIP_TITLE || id == CLIP_EMPTY
    fun clipRowOf(id: Int): Int = (id - CLIP_ROW0) / 3
    fun clipPartOf(id: Int): Int = (id - CLIP_ROW0) % 3 + ClipboardPage.BODY

    /** Screen readers treat nodes of this class as keyboard keys. */
    const val KEY_CLASS = "android.inputmethodservice.Keyboard\$Key"

    /** The class a node is announced as: the clipboard page's words are plain text, everything else a key. */
    fun nodeClass(id: Int): String = if (isClipText(id)) "android.widget.TextView" else KEY_CLASS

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

    /** The words for a clipboard node: what it does, then the clip's first line, so each row's buttons are told apart. */
    fun describeClip(part: Int, text: String, pinned: Boolean): String {
        val first = text.trim().lineSequence().first().trim().take(80)
        return when (part) {
            ClipboardPage.BODY -> "paste $first" + if (pinned) ", pinned" else ""
            ClipboardPage.PIN -> (if (pinned) "unpin " else "pin ") + first
            else -> "delete $first"
        }
    }

    /** An action on a key beyond a tap: [id], spoken as [label] (null for the phone's own words), picks the strip cell [item]. */
    class KeyAction(val id: Int, val label: String?, val item: Int)

    /**
     * The emoji key's hold strip for a screen reader, which has no hold gesture: long click is the globe, or the settings
     * where there is none, and "Clipboard" opens the clipboard page, offered only when the strip would show that cell.
     */
    fun keyActions(kind: KeyKind?, globe: Boolean, clipboard: Boolean): List<KeyAction> = if (kind != KeyKind.EMOJI) emptyList() else listOfNotNull(
        KeyAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null, if (globe) Layouts.ITEM_GLOBE else Layouts.ITEM_SETTINGS),
        if (clipboard) KeyAction(R.id.action_open_clipboard, "Clipboard", Layouts.ITEM_CLIPBOARD) else null,
    )
}
