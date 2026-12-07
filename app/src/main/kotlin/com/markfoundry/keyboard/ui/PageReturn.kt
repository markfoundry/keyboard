package com.markfoundry.keyboard.ui

/**
 * The numbers and symbols pages hand the letters back the way an iPhone does: type a punctuation mark, then the space
 * bar, and the letters are back. Any other key in between (a digit, delete, shift, a page key) cancels it, so numbers
 * typed with spaces stay on their page.
 */
class PageReturn {
    private var armed = false

    /** A key typed [text] on a numbers or symbols page. */
    fun typed(text: String) {
        armed = text.length == 1 && text[0] in CLOSERS
    }

    /** Space was tapped: true when the letters should come back. Either way it is spent. */
    fun space(): Boolean {
        val back = armed
        armed = false
        return back
    }

    /** Anything else was pressed, or the page changed. */
    fun reset() {
        armed = false
    }

    private companion object {
        /** The marks that end a phrase or a word. Not "-", "/", "@", "(" or a currency sign: those sit inside what is being typed. */
        const val CLOSERS = ".,?!'\":;)]}%"
    }
}
