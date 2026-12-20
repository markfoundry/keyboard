package com.markfoundry.keyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.KeySet

/** The user's typing switches, copied from Prefs when a field opens. A plain class so [FieldRules] stays testable. */
class TypingPrefs(
    val suggestions: Boolean = true,
    val autocorrect: Boolean = true,
    val autoCap: Boolean = true,
    val doubleSpace: Boolean = true,
    val smartPunct: Boolean = true,
    val capsLock: Boolean = true,
    val glide: Boolean = true,
    val glideDeleteByWord: Boolean = true,
    val emojiSuggest: Boolean = true,
    val emojiShortcode: Boolean = true,
    val clipboard: Boolean = true,
    val codeChip: Boolean = true,
)

/** Decides, from what a field says about itself, which typing rules apply. Pure: only Android constants, no calls. */
object FieldRules {
    fun config(inputType: Int, imeOptions: Int, prefs: TypingPrefs): FieldConfig {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val isText = cls == InputType.TYPE_CLASS_TEXT
        val password = (isText && variation in PASSWORD_VARIATIONS) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val plainEntry = isText && variation in PLAIN_ENTRY_VARIATIONS
        val noSuggestions = (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val smart = isText && !password && !plainEntry && !noSuggestions
        val noLearning = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        // "No suggestions" is often a habit (Instagram, every autocomplete=off box), but auto-correct asked for outright
        // is a choice: Instagram's message box sets both. Such a field is corrected and learned like any text field (a
        // reverted correction has to be teachable), but never expanded or restyled. Not a web box: Chrome and WebViews
        // set auto-correct on those by default, so there only autocomplete=off (a username, a coupon) says anything.
        val webBox = variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        val asksToCorrect = isText && !password && !plainEntry && !webBox && (inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0
        val corrects = smart || asksToCorrect
        // The bar only offers words, it never changes the text. Apps ask for "no suggestions" out of habit (Instagram, the
        // browser address bar, every autocomplete=off box), so that request does not hide it; it still keeps correction,
        // shortcuts and learning out of the field.
        val offersWords = isText && !password && variation !in EMAIL_VARIATIONS

        val multiLine = isText && (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val imeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val action = when {
            noEnterAction -> 0
            multiLine && (imeAction == EditorInfo.IME_ACTION_UNSPECIFIED || imeAction == EditorInfo.IME_ACTION_NONE) -> 0
            imeAction in ACTIONS -> imeAction
            else -> 0
        }
        val autoCap = prefs.autoCap && isText && !password && !plainEntry
        // A name is spelled the way its owner spells it, and a field that completes by itself (a search box with its
        // own drop-down) knows its words better than we do: both get suggestions, neither is corrected.
        val name = isText && variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME
        val completesItself = isText && (inputType and InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE) != 0
        return FieldConfig(
            suggest = prefs.suggestions && offersWords,
            learn = corrects && !noLearning,
            autoCap = autoCap,
            autocorrect = prefs.autocorrect && corrects && !name && !completesItself,
            doubleSpace = prefs.doubleSpace && isText && !password && !plainEntry,
            action = action,
            capSentences = autoCap && (inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0,
            // Slide to type is for text fields only. Browsers ask for "no suggestions" or a URL or email type on the
            // address bar and on most search and login boxes, and none of that says the user may not glide. A field
            // with no text class (a terminal, a game, a number, phone or date field) wants keys, not whole words.
            glide = prefs.glide && isText && !password,
            glideSpaces = !(isText && variation in EMAIL_VARIATIONS),
            attachAfterGlide = isText && variation == InputType.TYPE_TEXT_VARIATION_URI,
            smartPunct = prefs.smartPunct && smart,
            capsLock = prefs.capsLock,
            glideDeleteByWord = prefs.glideDeleteByWord,
            textReplace = smart,
            remember = !password && !noLearning,
            emojiSuggest = prefs.emojiSuggest && prefs.suggestions && smart && !noLearning,
            // Typing ":" is a request, so a field that only says "no suggestions" (a chat box) still gets it.
            emojiShortcode = prefs.emojiShortcode && isText && !password && !plainEntry,
            clipboard = prefs.clipboard && !password,
            // A numeric PIN box is where a code goes, so only a text password field keeps the button away.
            codeChip = prefs.codeChip && !(isText && password),
            password = password,
        )
    }

    /** Which keys the field gets. The class is checked first: text variations and number flags share bits. */
    fun keySet(inputType: Int): KeySet {
        when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> return KeySet(
                FieldKind.NUMBER,
                decimal = (inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0,
                signed = (inputType and InputType.TYPE_NUMBER_FLAG_SIGNED) != 0,
            )
            InputType.TYPE_CLASS_PHONE -> return KeySet(FieldKind.PHONE)
            InputType.TYPE_CLASS_TEXT -> {}
            else -> return KeySet.TEXT
        }
        return when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> KeySet(FieldKind.EMAIL)
            InputType.TYPE_TEXT_VARIATION_URI -> KeySet(FieldKind.URL)
            else -> KeySet.TEXT
        }
    }

    /** Fields that open on the numbers page of the full keyboard. Number and phone fields get their own pads. */
    fun startsOnNumbers(inputType: Int) = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_DATETIME

    fun returnLabel(action: Int) = when (action) {
        EditorInfo.IME_ACTION_GO -> "go"
        EditorInfo.IME_ACTION_SEARCH -> "search"
        EditorInfo.IME_ACTION_SEND -> "send"
        EditorInfo.IME_ACTION_NEXT -> "next"
        EditorInfo.IME_ACTION_PREVIOUS -> "prev"
        EditorInfo.IME_ACTION_DONE -> "done"
        else -> "return"
    }

    /** The return key turns blue when it finishes something (go, search, send, done); new line and next stay grey. */
    fun returnAccent(action: Int) = action in ACCENT_ACTIONS

    private val PASSWORD_VARIATIONS = setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
    )
    private val EMAIL_VARIATIONS = setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
    private val PLAIN_ENTRY_VARIATIONS = setOf(
        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
        InputType.TYPE_TEXT_VARIATION_FILTER,
    )
    private val ACCENT_ACTIONS = setOf(
        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_DONE,
    )
    private val ACTIONS = setOf(
        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_NEXT,
        EditorInfo.IME_ACTION_PREVIOUS, EditorInfo.IME_ACTION_DONE,
    )
}
