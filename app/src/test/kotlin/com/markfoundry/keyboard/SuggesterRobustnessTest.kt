package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** suggest() runs on every key, on two threads: it must never throw, whatever is typed. */
class SuggesterRobustnessTest {
    private val suggester = Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next)

    @Test fun longWordsNearTheLengthLimitDoNotThrow() {
        val dict = Assets.dict
        var longest = 0
        for (i in 0 until dict.size) {
            val w = dict.key(i)
            if (w.length > longest) longest = w.length
            if (w.length < 16) continue
            // One and two letters short of a long word, and one letter over it.
            suggester.suggest(w.substring(1))
            suggester.suggest(w.substring(0, w.length - 2))
            suggester.suggest(w + "q")
            suggester.suggest(w.removeRange(3, 5))
        }
        println("longest dictionary word: $longest letters")
    }

    @Test fun oddInputDoesNotThrow() {
        val rnd = Random(7)
        val alphabet = "abcdefghijklmnopqrstuvwxyz'éñüßİıΩжAZ"
        for (round in 0 until 4000) {
            val len = 1 + rnd.nextInt(40)
            val sb = StringBuilder()
            repeat(len) { sb.append(alphabet[rnd.nextInt(alphabet.length)]) }
            val typed = sb.toString()
            assertEquals(typed, suggester.suggest(typed, if (rnd.nextBoolean()) "the" else null, rnd.nextBoolean()).typed)
        }
        for (w in listOf("'", "''", "a'", "'s", "x's", "İ", "ß", "a".repeat(31), "a".repeat(32), "a".repeat(200))) suggester.suggest(w)
    }
}
