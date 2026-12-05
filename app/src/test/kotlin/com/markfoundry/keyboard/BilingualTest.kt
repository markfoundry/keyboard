package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.OtherWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Someone who writes in two languages is not corrected in one for a word of the other. */
class BilingualTest {
    private val english = Languages.ENGLISH
    private val german = Languages.byId("de")
    private val french = Languages.byId("fr")
    private val hinglish = Languages.HINGLISH
    private val germanWords = Fixtures.wordList("und" to 220, "ich" to 215, "nicht" to 210, "wie" to 200, "gut" to 190, "danke" to 180, "für" to 200)
    private val frenchWords = Fixtures.wordList("merci" to 200, "oui" to 190, "bonjour" to 180)

    private val others = OtherWords()
    private fun suggester(active: com.markfoundry.keyboard.engine.LanguageSpec) = when (active) {
        english -> Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next, english) { others.knows(english, it) }
        else -> Suggester(germanWords, emptyMap(), UserWords(null), null, german) { others.knows(german, it) }
    }

    private fun bothOn() {
        others.enable(listOf(english, german))
        others.add(english, Assets.dict)
        others.add(german, germanWords)
    }

    @Test fun withoutTheOtherLanguageAGermanWordIsATypoInEnglish() {
        val r = suggester(english).suggest("nicht")
        assertFalse(r.typedValid)
        assertEquals("night", r.autocorrect)
    }

    @Test fun aWordOfAnotherEnabledLanguageIsLeftAloneAndNotFlagged() {
        bothOn()
        val s = suggester(english)
        for (w in listOf("nicht", "Nicht", "danke", "für")) {
            val r = s.suggest(w)
            assertTrue("$w is flagged as unknown", r.typedValid)
            assertNull("$w was corrected to ${r.autocorrect}", r.autocorrect)
            assertNull(r.split)
            assertEquals("it stays the first thing offered, as typed", w, r.items.first())
        }
    }

    @Test fun itWorksInBothDirections() {
        bothOn()
        val r = suggester(german).suggest("night")
        assertTrue(r.typedValid)
        assertNull(r.autocorrect)
        assertFalse("without English it is a slip for nicht", Suggester(germanWords, emptyMap(), UserWords(null), null, german).suggest("night").typedValid)
    }

    @Test fun candidatesAndPredictionsStillComeFromTheLanguageBeingTyped() {
        bothOn()
        val s = suggester(english)
        assertEquals("a real typo is still fixed, in English", "the", s.suggest("teh").autocorrect)
        assertEquals("night", s.suggest("nighr").autocorrect)
        val completions = s.suggest("dank").items
        assertFalse("German completions are not offered while typing English: $completions", "danke" in completions)
        val next = s.predictNext("thank", false)
        assertEquals("you", next.first())
        assertTrue(next.none { germanWords.indexOf(it.lowercase()) >= 0 && Assets.dict.indexOf(it.lowercase()) < 0 })
    }

    @Test fun aLanguageThatIsSwitchedOffNoLongerVouches() {
        bothOn()
        others.enable(listOf(english))
        assertFalse(others.knows(english, "nicht"))
        assertEquals("night", suggester(english).suggest("nicht").autocorrect)
        assertNull("its word list was let go", others.get(german))
    }

    @Test fun aLanguageWhoseListIsNotLoadedYetVouchesForNothing() {
        others.enable(listOf(english, german, french))
        others.add(english, Assets.dict)
        assertEquals(listOf(german, french), others.missing())
        assertFalse(others.knows(english, "nicht"))
        others.add(german, germanWords)
        assertTrue(others.knows(english, "nicht"))
        assertEquals(listOf(french), others.missing())
        others.add(french, frenchWords)
        assertTrue(others.knows(english, "merci") && others.knows(german, "merci"))
        assertFalse("a language does not vouch for itself", others.knows(french, "merci"))
    }

    @Test fun aListForALanguageThatIsNotOnIsNotKept() {
        others.enable(listOf(english))
        others.add(german, germanWords)
        assertNull(others.get(german))
    }

    /** Hinglish spells Hindi so freely that "teh" and "un" are words in it: English typing must still fix them. */
    @Test fun hinglishDoesNotVouchForWordsWhileTypingEnglish() {
        val hinglishWords = Fixtures.wordList("teh" to 120, "hai" to 220, "nahi" to 210)
        others.enable(listOf(english, hinglish))
        others.add(english, Assets.dict)
        others.add(hinglish, hinglishWords)
        assertFalse(others.knows(english, "teh"))
        assertEquals("the", suggester(english).suggest("teh").autocorrect)
    }

    @Test fun theCheckOnlyRunsForWordsTheLanguageDoesNotKnow() {
        var asked = 0
        val s = Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next, english) { asked++; false }
        s.suggest("hello")
        s.suggest("the")
        assertEquals(0, asked)
        s.suggest("nicht")
        assertEquals(1, asked)
    }
}
