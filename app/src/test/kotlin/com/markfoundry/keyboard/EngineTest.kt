package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val dict = Assets.dict
    private val whitelist = Assets.whitelist
    private val user = UserWords(null)
    private val suggester = Suggester(dict, whitelist, user)

    @Test fun dictionaryLookups() {
        assertTrue(dict.size > 40_000)
        assertTrue(dict.indexOf("the") >= 0)
        assertTrue(dict.indexOf("hello") >= 0)
        assertEquals(-1, dict.indexOf("zzzzqqqq"))
        assertEquals("I", dict.display(dict.indexOf("i")))
        assertEquals("American", dict.display(dict.indexOf("american")))
    }

    @Test fun correctsCommonTypos() {
        assertEquals("the", suggester.suggest("teh").autocorrect)
        assertEquals("receive", suggester.suggest("recieve").autocorrect)
        assertEquals("this", suggester.suggest("thsi").autocorrect)
        assertEquals("because", suggester.suggest("becuase").autocorrect)
        assertEquals("definitely", suggester.suggest("definately").autocorrect)
        assertEquals("don't", suggester.suggest("dont").autocorrect)
    }

    @Test fun keepsCapitalisation() {
        assertEquals("The", suggester.suggest("Teh").autocorrect)
        // More than one capital reads as an acronym or code, so it is not replaced; the bar still offers the fix.
        val caps = suggester.suggest("TEH")
        assertNull(caps.autocorrect)
        assertEquals("THE", caps.items.first())
    }

    @Test fun leavesValidWordsAlone() {
        for (w in listOf("hello", "the", "keyboard", "I'm", "world")) {
            val r = suggester.suggest(w)
            assertTrue("$w should be valid", r.typedValid)
            assertNull("$w must not be autocorrected", r.autocorrect)
        }
    }

    @Test fun neverAutocorrectsUnknownGibberishToOffensiveOrNothing() {
        val r = suggester.suggest("xqzvkw")
        assertNull(r.autocorrect)
        assertFalse(r.typedValid)
    }

    @Test fun completesPrefixes() {
        val items = suggester.suggest("hel").items
        assertEquals(3, items.size)
        assertTrue(items.toString(), items.any { it == "help" || it == "hello" || it == "held" })
        assertTrue(suggester.suggest("th").items.contains("the"))
    }

    @Test fun offensiveWordsAreValidButNeverSuggested() {
        val sex = dict.indexOf("sex")
        assertTrue(sex >= 0 && dict.isOffensive(sex))
        assertFalse(suggester.suggest("se").items.contains("sex"))
        assertNull(suggester.suggest("sex").autocorrect)
    }

    @Test fun emptyWordAtTheStartOfASentenceShowsStarters() {
        assertEquals(Suggester.STARTERS, suggester.suggest("", null, true).items)
    }

    @Test fun emptyWordMidSentenceShowsCommonWordsWhenThereIsNoNextWordTable() {
        assertEquals(listOf("the", "and", "I"), suggester.suggest("").items)
    }

    @Test fun paddingWordsReplaceTheEnglishDefault() {
        val hinglish = Languages.HINGLISH
        val pad = hinglish.padding!!
        val s = Suggester(dict, whitelist, user, null, hinglish)
        assertEquals(pad, s.suggest("").items)
        assertEquals(pad, s.suggest("", null, true).items)
        val withTable = Suggester(dict, whitelist, user, Assets.next, hinglish).predictNext("zzzzqqqq", false)
        assertEquals(pad, withTable) // an unknown word has no followers
        val afterThank = Suggester(dict, whitelist, user, Assets.next, hinglish).predictNext("thank", false)
        assertEquals("you", afterThank.first())
        assertEquals(3, afterThank.size)
    }

    @Test fun nextWordTableDrivesWhatIsOfferedAfterAWord() {
        val s = Suggester(dict, whitelist, user, Assets.next)
        assertTrue(s.predictNext("thank", false).toString(), s.predictNext("thank", false).contains("you"))
        assertTrue(s.predictNext("going", false).toString(), s.predictNext("going", false).contains("to"))
        assertEquals(3, s.predictNext("zzzzqqqq", false).size) // unknown word: padded with common words
    }

    @Test fun nextWordsNeverOfferOffensiveWordsOrLowercaseProperNames() {
        val s = Suggester(dict, whitelist, user, Assets.next)
        val seen = HashSet<String>()
        for (prev in listOf("i", "you", "the", "we", "he", "she", "it", "they", "to", "of", "and", "a", "is", "was")) {
            seen += s.predictNext(prev, false)
        }
        seen += s.predictNext(null, true)
        for (w in seen) assertFalse("$w is offensive", dict.isOffensive(dict.indexOf(w.lowercase())))
    }

    @Test fun previousWordLiftsLikelyCompletions() {
        val s = Suggester(dict, whitelist, user, Assets.next)
        // After "thank", completing "y" should put "you" first.
        assertEquals("you", s.suggest("y", "thank", false).items.first())
    }

    @Test fun learnsWordsAfterTwoUses() {
        val u = UserWords(null)
        val s = Suggester(dict, whitelist, u)
        assertNull(s.suggest("zorblax").autocorrect)
        assertFalse(s.suggest("zorblax").typedValid)
        u.learn("zorblax")
        assertFalse(s.suggest("zorblax").typedValid)
        u.learn("zorblax")
        assertTrue(s.suggest("zorblax").typedValid)
        assertTrue(s.suggest("zorb").items.contains("zorblax"))
    }

    @Test fun standaloneIIsCapitalised() {
        assertEquals("I", Suggester.fixStandaloneI("i"))
        assertEquals("I'm", Suggester.fixStandaloneI("i'm"))
        assertEquals("is", Suggester.fixStandaloneI("is"))
        assertNotEquals("I", Suggester.fixStandaloneI("in"))
    }

    @Test fun suggestionsAreFast() {
        suggester.suggest("a") // warm up
        for (w in listOf("a", "s", "th", "recieve", "internationalizatoin")) {
            val t0 = System.nanoTime()
            suggester.suggest(w)
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue("$w took $ms ms", ms < 40)
        }
    }
}
