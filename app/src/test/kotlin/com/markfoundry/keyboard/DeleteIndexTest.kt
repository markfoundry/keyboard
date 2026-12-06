package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.DeleteIndex
import com.markfoundry.keyboard.engine.TypingCost
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteIndexTest {
    private val dict = Assets.dict
    private val index = DeleteIndex.of(dict)

    /** Checked against a scan of the whole dictionary: nothing within reach may be missed. */
    @Test fun findsEveryWordWithinReach() {
        val scratch = TypingCost.Scratch()
        val typos = listOf("ab", "teh", "thsi", "wprld", "recieve", "tommorow", "definatly", "neccesary", "beggining",
            "acrors", "kmowlegde", "internationalizatoin", "abcdefghij")
        for (typed in typos) {
            val long = typed.length >= DeleteIndex.LONG_WORD
            val found = index.candidates(typed, if (long) 2 else 1).toHashSet()
            for (i in 0 until dict.size) {
                if (dict.isOffensive(i)) continue
                val word = dict.key(i)
                val max = if (long && word.length >= DeleteIndex.LONG_WORD) 2 else 1
                if (TypingCost.edits(typed, word, max, scratch) <= max) assertTrue("$typed should reach $word", i in found)
            }
        }
    }

    @Test fun staysWithinTheMemoryAndTimeBudget() {
        assertTrue("index holds ${index.bytes} bytes", index.bytes <= 40L * 1024 * 1024)
        val best = (1..3).minOf {
            val t0 = System.nanoTime()
            DeleteIndex.build(dict)
            (System.nanoTime() - t0) / 1e6
        }
        // A guard against a slow-down in kind (a build that takes seconds), loose enough for a busy or shared CI runner.
        assertTrue("index build took $best ms", best <= 600)
    }

    @Test fun isBuiltOncePerDictionary() {
        assertTrue(DeleteIndex.of(dict) === index)
    }
}
