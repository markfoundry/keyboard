package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionsTest {
    private val s = Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next)

    @Test fun fixesTwoSlipsInALongWord() {
        assertEquals("necessary", s.suggest("neccesary").autocorrect)
        assertEquals("beginning", s.suggest("beggining").autocorrect)
        assertEquals("tomorrow", s.suggest("tommorow").items.first()) // offered, though not sure enough to replace
    }

    @Test fun shortWordsOnlyReachOneEdit() {
        // "tgst" is two near misses from "that" but one letter from "test".
        val items = s.suggest("tgst").items
        assertFalse(items.toString(), items.contains("that"))
        assertEquals("test", items.first())
    }

    @Test fun aNeighbouringKeyBeatsAMoreCommonWordFarAway() {
        // r sits next to t ("actors") and far from s ("across", the more common word); same for s, a and t.
        assertEquals("actors", s.suggest("acrors").autocorrect)
        assertEquals("agenda", s.suggest("agends").autocorrect)
    }

    @Test fun leavesDigitsAndCapitalsAlone() {
        assertNull(s.suggest("h3llo").autocorrect)
        assertNull(s.suggest("TEH").autocorrect)
        assertEquals("I'M", s.suggest("IM").autocorrect) // the whitelist may still add a missing apostrophe
    }

    /** "OS" was "IS" and "AMD" was "AND": in capitals the whitelist may not change a letter. */
    @Test fun capitalsAreNotWhitelistedIntoAnotherWord() {
        for (w in listOf("OS", "AMD", "UF", "WIERD", "MoT", "oS")) assertNull(w, s.suggest(w).autocorrect)
        assertEquals("A LOT", s.suggest("ALOT").autocorrect)
        assertEquals("Is", s.suggest("Os", null, true).autocorrect) // one capital at a sentence start is ordinary typing
        assertEquals("is", s.suggest("os").autocorrect)
        assertNull(s.suggest("tEh").autocorrect) // a capital past the first letter is not ordinary typing
    }

    @Test fun neverAutocorrectsIntoAnAcronym() {
        assertNull(s.suggest("omg").autocorrect)
        assertNull(s.suggest("Omg", null, true).autocorrect) // auto-capital at the start of a sentence
    }

    @Test fun possessivesOfKnownWordsAreWords() {
        val r = s.suggest("Amazon's")
        assertTrue(r.typedValid)
        assertNull(r.autocorrect)
    }

    @Test fun ambiguousSlipsAreOfferedNotForced() {
        // "nou" could be no, not, now or noun, and none of them is a near-key slip, so nothing is replaced.
        assertNull(s.suggest("nou").autocorrect)
    }

    @Test fun proposesASplitForAMissedSpace() {
        val r = s.suggest("helloworld")
        assertEquals("hello" to "world", r.split)
        assertNull(r.autocorrect)
        assertEquals("Thank" to "you", s.suggest("Thankyou").split)
        assertEquals("of" to "the", s.suggest("ofthe").split)
        val runOns = CorrectionBench.sample().filter { ' ' in it.target }
        for (c in runOns) assertEquals(c.typo, c.target, s.suggest(c.typo).split?.let { "${it.first} ${it.second}" })
    }

    @Test fun noSplitForRealWordsOrWhenOneWordFits() {
        assertNull(s.suggest("together").split)
        val r = s.suggest("aparent") // "apparent", not "a parent"
        assertNull(r.split)
        assertEquals("apparent", r.autocorrect)
        assertNull(s.suggest("HELLOWORLD").split) // capitals are left alone
    }

    @Test fun overCorrectionStaysBelowTheBaseline() {
        for (atStart in listOf(false, true)) {
            val over = CorrectionBench.overCorrections(s, CorrectionBench.guard(), atStart)
            assertTrue("${over.size} guard words changed: $over", over.size <= 35) // 50 before the delete index
        }
    }

    @Test fun sampleTyposAreFixed() {
        val score = CorrectionBench.score("sample", s, CorrectionBench.sample().filter { ' ' !in it.target })
        assertTrue(score.toString(), score.fixed >= 92) // 87 before the delete index
        assertTrue(score.toString(), score.top3 >= 104) // 91 before
    }

    @Test fun suggestStaysFast() {
        val p99 = CorrectionBench.latencyP99(s, CorrectionBench.sample().map { it.typo } + CorrectionBench.guard())
        assertTrue("p99 $p99 ms", p99 <= 10.0)
    }

    /** A name typed in lowercase gets its capital; a word that is just as common in lowercase does not. */
    @Test fun namesAreCapitalised() {
        for ((typed, name) in listOf("india" to "India", "monday" to "Monday", "american" to "American", "april" to "April",
            "english" to "English", "sunday" to "Sunday", "london" to "London", "i'm" to "I'm")) {
            val r = s.suggest(typed)
            assertTrue(typed, r.typedValid)
            assertEquals(typed, name, r.autocorrect)
            assertEquals(name, r.items.first())
        }
        assertNull(s.suggest("INDIA").autocorrect)
        assertNull(s.suggest("iNDIA").autocorrect)
        assertNull(s.suggest("India").autocorrect)
        assertNull(s.suggest("nasa").autocorrect) // acronyms are not names
        assertNull(Suggester(Assets.dict, Assets.whitelist, UserWords(null)).suggest("india").autocorrect) // no table, no names
    }

    @Test fun aNameTheUserKeepsInLowercaseStaysLowercase() {
        val user = UserWords(null)
        val s = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
        assertEquals("Dev", s.suggest("dev").autocorrect)
        user.learn("dev", 2) // what the keyboard does when the capital is taken back
        assertNull(s.suggest("dev").autocorrect)
    }

    @Test fun ordinaryWordsWithACapitalFormStayLowercase() {
        for (w in listOf("march", "may", "will", "bill", "mark", "polish", "turkey", "states", "god", "apple", "jack",
            "frank", "grace", "hope", "rose", "lord")) {
            assertNull("$w -> ${s.suggest(w).autocorrect}", s.suggest(w).autocorrect)
        }
    }
}
