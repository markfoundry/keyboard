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
        assertEquals("I'M", s.suggest("IM").autocorrect) // the whitelist always applies
    }

    @Test fun neverTurnsLowercaseIntoAnAcronym() {
        assertNull(s.suggest("omg").autocorrect)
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

    @Test fun overCorrectionStaysBelowTheBaseline() {
        val over = CorrectionBench.overCorrections(s, CorrectionBench.guard())
        assertTrue("${over.size} guard words changed: $over", over.size <= 35) // 50 before the delete index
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
}
