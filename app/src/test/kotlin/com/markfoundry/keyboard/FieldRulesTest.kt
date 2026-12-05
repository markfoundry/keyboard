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
import android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME
import android.text.InputType.TYPE_TEXT_VARIATION_URI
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

    @Test fun passwordsAndNoSuggestionFieldsGetNoSuggestionsLearningOrCorrection() {
        for (type in listOf(
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
        )) {
            val c = config(type)
            assertFalse(c.suggest || c.learn || c.autocorrect)
        }
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD).autoCap)
    }

    @Test fun emailAndUrlFieldsAreNeitherCorrectedNorCapitalised() {
        for (variation in listOf(TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_URI)) {
            val c = config(TYPE_CLASS_TEXT or variation or TYPE_TEXT_FLAG_CAP_SENTENCES)
            assertFalse(c.suggest || c.autocorrect || c.autoCap || c.capSentences)
        }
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
        assertFalse(config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI).glide)
        val off = config(TYPE_CLASS_TEXT, p = TypingPrefs(capsLock = false, glideDeleteByWord = false))
        assertFalse(off.capsLock || off.glideDeleteByWord)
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
