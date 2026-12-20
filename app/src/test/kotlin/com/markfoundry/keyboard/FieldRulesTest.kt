package com.markfoundry.keyboard

import android.text.InputType.TYPE_CLASS_NUMBER
import android.text.InputType.TYPE_CLASS_PHONE
import android.text.InputType.TYPE_CLASS_TEXT
import android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
import android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
import android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
import android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
import android.text.InputType.TYPE_CLASS_DATETIME
import android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
import android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
import android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
import android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT
import android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
import android.text.InputType.TYPE_TEXT_VARIATION_FILTER
import android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME
import android.text.InputType.TYPE_TEXT_VARIATION_URI
import android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
import android.view.inputmethod.EditorInfo.IME_ACTION_DONE
import android.view.inputmethod.EditorInfo.IME_ACTION_GO
import android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
import android.view.inputmethod.EditorInfo.IME_ACTION_PREVIOUS
import android.view.inputmethod.EditorInfo.IME_ACTION_SEND
import android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
import android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION
import android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.FieldRules
import com.markfoundry.keyboard.ime.TypingPrefs
import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.KeySet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldRulesTest {
    private val prefs = TypingPrefs()
    private fun config(type: Int, options: Int = 0, p: TypingPrefs = prefs): FieldConfig = FieldRules.config(type, options, p)

    @Test fun plainTextGetsEveryTypingAid() {
        val c = config(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_CAP_SENTENCES)
        assertTrue(c.suggest && c.learn && c.autoCap && c.autocorrect && c.doubleSpace && c.capSentences)
    }

    @Test fun passwordsGetNoSuggestionsLearningOrCorrection() {
        for (type in listOf(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD)) {
            val c = config(type)
            assertFalse(c.suggest || c.learn || c.autocorrect)
        }
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD).autoCap)
    }

    @Test fun emailFieldsGetNoSuggestionsAndUrlFieldsOnlyTheBar() {
        for (variation in listOf(TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_URI)) {
            val c = config(TYPE_CLASS_TEXT or variation or TYPE_TEXT_FLAG_CAP_SENTENCES)
            assertFalse(c.autocorrect || c.autoCap || c.capSentences || c.learn)
        }
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS).suggest)
        assertTrue(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI).suggest)
    }

    @Test fun addressesHaveNoDoubleSpaceFullStop() {
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS).doubleSpace)
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI).doubleSpace)
    }

    @Test fun keySetFollowsTheFieldType() {
        fun kind(type: Int) = FieldRules.keySet(type).kind
        assertEquals(FieldKind.TEXT, kind(TYPE_CLASS_TEXT))
        assertEquals(FieldKind.EMAIL, kind(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertEquals(FieldKind.EMAIL, kind(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
        assertEquals(FieldKind.TEXT, kind(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_SUBJECT))
        assertEquals(FieldKind.URL, kind(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI))
        // A number password shares its variation bits with a web address, and number flags share bits with text ones.
        assertEquals(KeySet(FieldKind.NUMBER), FieldRules.keySet(TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD))
        assertEquals(KeySet(FieldKind.NUMBER, decimal = true), FieldRules.keySet(TYPE_CLASS_NUMBER or TYPE_NUMBER_FLAG_DECIMAL))
        assertEquals(KeySet(FieldKind.NUMBER, signed = true), FieldRules.keySet(TYPE_CLASS_NUMBER or TYPE_NUMBER_FLAG_SIGNED))
        assertEquals(KeySet(FieldKind.PHONE), FieldRules.keySet(TYPE_CLASS_PHONE))
        assertEquals(FieldKind.TEXT, kind(TYPE_CLASS_DATETIME))
        assertTrue(FieldRules.startsOnNumbers(TYPE_CLASS_DATETIME))
        assertFalse(FieldRules.startsOnNumbers(TYPE_CLASS_NUMBER))
    }

    @Test fun smartPunctuationOnlyInOrdinaryTextFields() {
        assertTrue(config(TYPE_CLASS_TEXT).smartPunct)
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE,
        )) assertFalse(config(type).smartPunct)
        assertFalse(config(TYPE_CLASS_TEXT, p = TypingPrefs(smartPunct = false)).smartPunct)
    }

    @Test fun numberAndPhoneFieldsGetNoTextRules() {
        for (type in listOf(TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE)) {
            val c = config(type)
            assertFalse(c.suggest || c.learn || c.autoCap || c.autocorrect || c.doubleSpace)
        }
    }

    @Test fun userSwitchesTurnTheAidsOff() {
        val c = config(TYPE_CLASS_TEXT, p = TypingPrefs(suggestions = false, autocorrect = false, autoCap = false, doubleSpace = false))
        assertFalse(c.suggest || c.autocorrect || c.autoCap || c.doubleSpace)
        assertTrue(c.learn)
    }

    @Test fun slideToTypeFollowsTheSettingAndTheField() {
        assertTrue(config(TYPE_CLASS_TEXT).glide)
        assertFalse(config(TYPE_CLASS_TEXT, p = TypingPrefs(glide = false)).glide)
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD).glide)
        val off = config(TYPE_CLASS_TEXT, p = TypingPrefs(capsLock = false, glideDeleteByWord = false))
        assertFalse(off.capsLock || off.glideDeleteByWord)
    }

    /** What Chrome reports for its address bar, a url box, an email box and a page input with autocomplete and spellcheck off. */
    private val addressBar = 0x80011
    private val urlBox = 0x11
    private val webEmailBox = 0xd1
    private val noSuggestionsInput = 0x840a1
    /** The same box with spellcheck left on (a username, a coupon): Chrome and WebViews put auto-correct on every web box. */
    private val noSuggestionsWebBox = 0x880a1
    private val noSuggestionsWebBoxCaps = 0x8c0a1

    @Test fun slideToTypeWorksWhereverThereAreLettersExceptPasswords() {
        for (type in listOf(
            addressBar, urlBox, webEmailBox, noSuggestionsInput,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_FILTER,
        )) assertTrue("glide in 0x${type.toString(16)}", config(type).glide)
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
        )) assertFalse("no glide in 0x${type.toString(16)}", config(type).glide)
        assertFalse("the setting still wins", config(addressBar, p = TypingPrefs(glide = false)).glide)
        assertFalse("number pads have no letters", config(TYPE_CLASS_NUMBER).glide)
        assertFalse("phone pads have no letters", config(TYPE_CLASS_PHONE).glide)
    }

    /** A field with no text class takes keys, not words: a terminal or a game (TYPE_NULL), numbers, phone numbers, dates. */
    @Test fun slideToTypeIsOnlyForTextFields() {
        for (type in listOf(
            0, TYPE_TEXT_FLAG_NO_SUGGESTIONS, TYPE_TEXT_FLAG_MULTI_LINE, // TYPE_NULL, bare and with text flags left on it
            TYPE_CLASS_NUMBER, TYPE_CLASS_NUMBER or TYPE_NUMBER_FLAG_DECIMAL, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME,
        )) assertFalse("no glide in 0x${type.toString(16)}", config(type).glide)
        assertTrue(config(TYPE_CLASS_TEXT).glide)
        assertTrue(config(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE).glide)
    }

    @Test fun aGlidedWordIsFollowedByASpaceExceptInEmailFields() {
        for (type in listOf(addressBar, urlBox, noSuggestionsInput, TYPE_CLASS_TEXT, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_FILTER)) {
            assertTrue("spaces in 0x${type.toString(16)}", config(type).glideSpaces)
        }
        for (type in listOf(webEmailBox, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS)) {
            assertFalse("no spaces in 0x${type.toString(16)}", config(type).glideSpaces)
        }
    }

    /** Instagram's message box: plain text, several lines, capitals, auto-correct and no suggestions all asked for. */
    private val instagramMessage = 0x2ac001

    @Test fun fieldsThatAskForNoSuggestionsStillGetTheBarButNothingIsChangedOrLearned() {
        for (type in listOf(
            addressBar, urlBox, noSuggestionsInput, noSuggestionsWebBox, noSuggestionsWebBoxCaps,
            TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_FILTER,
        )) {
            val c = config(type)
            assertTrue("bar in 0x${type.toString(16)}", c.suggest)
            assertFalse("no correction in 0x${type.toString(16)}", c.autocorrect || c.textReplace || c.smartPunct)
            assertFalse("nothing learned in 0x${type.toString(16)}", c.learn || c.emojiSuggest)
            assertTrue(c.glide)
        }
    }

    @Test fun aFieldThatAsksForAutoCorrectOutrightGetsItAndLearnsEvenWithNoSuggestions() {
        val c = config(instagramMessage)
        assertTrue(c.suggest && c.autocorrect && c.learn)
        assertFalse("never expanded or restyled", c.textReplace || c.smartPunct || c.emojiSuggest)
        assertTrue(c.glide)
        assertFalse("the setting still wins", config(instagramMessage, p = TypingPrefs(autocorrect = false)).autocorrect)
        assertFalse("no personalised learning still wins", config(instagramMessage, IME_FLAG_NO_PERSONALIZED_LEARNING).learn)
    }

    /** On a web box the auto-correct flag is Chrome's default, not a request: only autocomplete=off says something there. */
    @Test fun onAWebBoxTheAutoCorrectFlagDoesNotOverrideNoSuggestions() {
        for (type in listOf(noSuggestionsWebBox, noSuggestionsWebBoxCaps)) {
            val c = config(type)
            assertFalse("no correction in 0x${type.toString(16)}", c.autocorrect)
            assertFalse("nothing learned in 0x${type.toString(16)}", c.learn)
        }
        val plainWebBox = config(0x80a1) // the same box without autocomplete=off
        assertTrue(plainWebBox.autocorrect && plainWebBox.learn)
    }

    @Test fun theAutoCorrectFlagDoesNotReachPasswordsAddressesNamesOrSelfCompletingBoxes() {
        val flag = android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD or flag, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or flag,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI or flag, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS or flag,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PERSON_NAME or flag, TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_AUTO_COMPLETE or flag,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_FILTER or flag,
        )) {
            val c = config(type)
            assertFalse("no correction in 0x${type.toString(16)}", c.autocorrect)
        }
        for (type in listOf(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD or flag, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI or flag)) {
            assertFalse("nothing learned in 0x${type.toString(16)}", config(type).learn)
        }
    }

    @Test fun emojiShortcodesWorkInTextFieldsEvenWhenTheyAskForNoSuggestions() {
        for (type in listOf(TYPE_CLASS_TEXT, noSuggestionsInput, instagramMessage, TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE)) {
            assertTrue("shortcodes in 0x${type.toString(16)}", config(type).emojiShortcode)
        }
        assertFalse("the setting wins", config(TYPE_CLASS_TEXT, p = TypingPrefs(emojiShortcode = false)).emojiShortcode)
    }

    @Test fun emojiShortcodesAreNeverOfferedWhereTheTextIsNotProse() {
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD, addressBar, urlBox, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        )) assertFalse("no shortcodes in 0x${type.toString(16)}", config(type).emojiShortcode)
    }

    @Test fun theCodeButtonIsOfferedEverywhereButTextPasswordFields() {
        for (type in listOf(TYPE_CLASS_TEXT, TYPE_CLASS_NUMBER, TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD, TYPE_CLASS_PHONE, noSuggestionsInput, addressBar)) {
            assertTrue("code button in 0x${type.toString(16)}", config(type).codeChip)
        }
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )) assertFalse("no code button in 0x${type.toString(16)}", config(type).codeChip)
    }

    @Test fun theCodeButtonHasItsOwnSwitch() {
        assertFalse(config(TYPE_CLASS_NUMBER, p = TypingPrefs(codeChip = false)).codeChip)
        assertTrue("clipboard off leaves it", config(TYPE_CLASS_NUMBER, p = TypingPrefs(clipboard = false)).codeChip)
        assertTrue("and the code switch leaves the clipboard one", config(TYPE_CLASS_TEXT, p = TypingPrefs(codeChip = false)).clipboard)
    }

    @Test fun noBarWhereTheTypedTextIsNotWords() {
        for (type in listOf(webEmailBox, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0xe1, 0x81, 0x91, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, 0)) {
            assertFalse("no bar in 0x${type.toString(16)}", config(type).suggest)
        }
        assertFalse("the setting still wins", config(instagramMessage, p = TypingPrefs(suggestions = false)).suggest)
    }

    @Test fun onlyAddressFieldsTakeASlashOrDotComBackToTheGlidedWord() {
        assertTrue(config(addressBar).attachAfterGlide)
        assertTrue(config(urlBox).attachAfterGlide)
        assertFalse(config(instagramMessage).attachAfterGlide)
        assertFalse(config(TYPE_CLASS_TEXT).attachAfterGlide)
    }

    @Test fun appsCanOptOutOfLearning() {
        assertFalse(config(TYPE_CLASS_TEXT, IME_FLAG_NO_PERSONALIZED_LEARNING).learn)
    }

    @Test fun returnKeyAction() {
        assertEquals(IME_ACTION_SEARCH, config(TYPE_CLASS_TEXT, IME_ACTION_SEARCH).action)
        assertEquals(0, config(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE).action)
        assertEquals(IME_ACTION_DONE, config(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE, IME_ACTION_DONE).action)
        assertEquals(0, config(TYPE_CLASS_TEXT, IME_ACTION_DONE or IME_FLAG_NO_ENTER_ACTION).action)
        assertEquals("search", FieldRules.returnLabel(IME_ACTION_SEARCH))
        assertEquals("return", FieldRules.returnLabel(0))
    }

    @Test fun returnKeyIsBlueOnlyWhenItFinishesSomething() {
        for (a in listOf(IME_ACTION_GO, IME_ACTION_SEARCH, IME_ACTION_SEND, IME_ACTION_DONE)) assertTrue(FieldRules.returnAccent(a))
        for (a in listOf(0, IME_ACTION_NEXT, IME_ACTION_PREVIOUS)) assertFalse(FieldRules.returnAccent(a))
    }

    // ---- review round 2 ----

    @Test fun namesGetSuggestionsButAreNeverCorrected() {
        val c = config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PERSON_NAME)
        assertFalse(c.autocorrect)
        assertTrue(c.suggest)
        assertTrue(c.glide)
    }

    @Test fun fieldsThatCompleteThemselvesAreNeverCorrected() {
        val c = config(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_AUTO_COMPLETE)
        assertFalse(c.autocorrect)
        assertTrue(c.suggest)
        assertTrue("plain text is still corrected", config(TYPE_CLASS_TEXT).autocorrect)
    }

    @Test fun passwordAndIncognitoFieldsRememberNothing() {
        assertTrue(config(TYPE_CLASS_TEXT).remember)
        assertTrue("an address field is not private", config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS).remember)
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD).remember)
        assertFalse(config(TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD).remember)
        assertFalse(config(TYPE_CLASS_TEXT, IME_FLAG_NO_PERSONALIZED_LEARNING).remember)
    }

    @Test fun theSameFieldAndSettingsGiveAnEqualConfig() {
        assertEquals(config(TYPE_CLASS_TEXT), config(TYPE_CLASS_TEXT))
        assertFalse(config(TYPE_CLASS_TEXT) == config(TYPE_CLASS_TEXT, p = TypingPrefs(autocorrect = false)))
    }
}
