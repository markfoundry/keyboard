package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.TypingCost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingCostTest {
    private val scratch = TypingCost.Scratch()
    private fun cost(typed: String, meant: String) = TypingCost.QWERTY.cost(typed, meant, scratch)

    @Test fun aNeighbouringKeyIsCheaperThanAFarOne() {
        // p sits right next to o; z is nowhere near it.
        assertEquals(TypingCost.PROXIMITY + TypingCost.DISTANCE_WEIGHT_LENGTH, cost("wprld", "world"), 1e-4f)
        assertEquals(TypingCost.FAR_SUBSTITUTION, cost("wzrld", "world"), 1e-4f)
    }

    @Test fun oneVowelForAnotherIsAPlainSubstitution() {
        assertEquals(TypingCost.SUBSTITUTION, cost("seperate", "separate"), 1e-4f)
    }

    @Test fun doubledLettersAreCheaperThanOtherMissingOrExtraOnes() {
        assertEquals(TypingCost.OMISSION_SAME_CHAR, cost("helo", "hello"), 1e-4f)
        assertEquals(TypingCost.OMISSION, cost("hllo", "hello"), 1e-4f)
        assertEquals(TypingCost.INSERTION_SAME_CHAR, cost("helllo", "hello"), 1e-4f)
        assertEquals(TypingCost.INSERTION, cost("helxlo", "hello"), 1e-4f)
    }

    @Test fun swappedLettersCostOneTransposition() {
        assertEquals(TypingCost.TRANSPOSITION, cost("recieve", "receive"), 1e-4f)
    }

    @Test fun aMissingApostropheIsFree() {
        assertEquals(0f, cost("dont", "don't"), 0f)
    }

    @Test fun theFirstLetterCostsExtra() {
        // The same slip (s for a) as the first letter and as the third.
        assertEquals(TypingCost.FIRST_LETTER, cost("sbc", "abc") - cost("bas", "baa"), 1e-4f)
    }

    @Test fun editsAreCountedAndCapped() {
        assertEquals(1, TypingCost.edits("teh", "the", 2, scratch))
        assertEquals(2, TypingCost.edits("tommorow", "tomorrow", 2, scratch))
        assertEquals(3, TypingCost.edits("abcd", "wxyz", 2, scratch))
        assertTrue(TypingCost.edits("a", "abcdef", 1, scratch) > 1)
    }
}
