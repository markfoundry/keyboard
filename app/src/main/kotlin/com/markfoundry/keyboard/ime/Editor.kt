package com.markfoundry.keyboard.ime

/** The text field being typed into. The service backs this with an InputConnection; tests back it with a string. */
interface Editor {
    fun commit(text: String)
    fun deleteBefore(n: Int)
    /** One backspace as a key event, so selections and emoji are deleted the way the app expects. */
    fun backspace()
    /** Up to [n] characters before the cursor, or null when the field could not be read (no connection, or it timed out). */
    fun textBefore(n: Int): String?
    /** Up to [n] characters after the cursor (after the selection, when there is one), or null when the field could not be read. */
    fun textAfter(n: Int): String?
    fun enter()
    fun action(id: Int)
    /** Android cap mode flags at the cursor (non-zero means "capitalise the next letter"). */
    fun capsMode(): Int
    fun moveCursor(steps: Int)
    /** Moves the cursor up (negative) or down by whole lines. */
    fun moveCursorLines(lines: Int)
    /** Selects [start] to [end] (a caret when equal), in the field's own character positions. */
    fun setSelection(start: Int, end: Int)
    fun batch(block: () -> Unit)
    /** Puts the copied picture into the field, when the field takes pictures. False when it could not. */
    fun pasteImage(): Boolean = false
}

/** What the controller changes on screen. */
interface KeyboardUi {
    fun setShift(state: Int)
    fun setSuggestions(left: String?, center: String?, right: String?, boldCenter: Boolean)
    /** The copied text on offer in the bar (one short line), or null when there is none. [code]: the label stands for a one-time code, not its text. */
    fun setClip(label: String?, image: Boolean = false, code: Boolean = false) {}
    /** Emoji search on or off, with what has been typed so far and the matching emoji to show in the bar. */
    fun setEmojiSearch(active: Boolean, query: String, results: List<String>)
    /** Typing is done for now (sent, or a ":fire:" shortcode closed): the numbers and symbols pages give the letters back. */
    fun lettersAgain() {}
}

/** Keeps slow work (suggestion and glide lookups) off the main thread. */
interface Scheduler {
    fun background(block: () -> Unit)
    fun main(block: () -> Unit)
    fun mainDelayed(delayMs: Long, block: () -> Unit)
}

/** Per-field behaviour, decided from the field's input type and the user's settings. */
data class FieldConfig(
    val suggest: Boolean,
    val learn: Boolean,
    val autoCap: Boolean,
    val autocorrect: Boolean,
    val doubleSpace: Boolean,
    /** IME action id (go, search, send...) or 0 to insert a new line. */
    val action: Int,
    /** The field asks for a capital at the start of each sentence. Used when the app's own cap-mode answer is missing. */
    val capSentences: Boolean = autoCap,
    /** Slide to type. On in every text field except passwords, whatever the field says about suggestions. */
    val glide: Boolean = true,
    /** A glided word is followed by a space. Off in email fields, where no space is ever valid. */
    val glideSpaces: Boolean = true,
    /** A "/" or ".com" after a glided word takes its space back: address fields. Full stops and commas always do. */
    val attachAfterGlide: Boolean = false,
    /** Curly quotes, em dash and ellipsis. Off where exact characters matter (addresses, passwords, numbers). */
    val smartPunct: Boolean = false,
    /** Double-tapping shift locks capitals. */
    val capsLock: Boolean = true,
    /** Delete right after a glided word removes all of it; otherwise it deletes one character. */
    val glideDeleteByWord: Boolean = true,
    /** The user's shortcuts are typed out (omw -> On my way!). */
    val textReplace: Boolean = false,
    /** Nothing typed here is kept for later, recent emoji included: false in password and incognito fields. */
    val remember: Boolean = true,
    /** The bar may offer what was just copied. Off in password fields. */
    val clipboard: Boolean = false,
    /** The bar offers an emoji for the word being typed ("pizza", "love"). */
    val emojiSuggest: Boolean = false,
    /** ":" and a word (":fire") shows matching emoji in the bar, and ":fire:" types the emoji. */
    val emojiShortcode: Boolean = false,
    /** The bar may offer "Paste code" for a one-time code an app copied as sensitive. Off only in text password fields. */
    val codeChip: Boolean = false,
    /** A password field: the clipboard history is not offered here. */
    val password: Boolean = false,
) {
    companion object {
        val PLAIN = FieldConfig(suggest = false, learn = false, autoCap = false, autocorrect = false, doubleSpace = false, action = 0, glide = false)
    }
}
