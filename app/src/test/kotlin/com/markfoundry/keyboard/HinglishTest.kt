package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Dictionary
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.NextWords
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishTest {
    private val dir = File("src/main/assets/dict")
    private val dict = Dictionary.load(File(dir, "hi_Latn.bin").inputStream())
    private val next = NextWords.load(File(dir, "hi_Latn.next.bin").inputStream(), dict.crc)
    private val suggester = Suggester(dict, Assets.whitelist, UserWords(null), next)

    @Test fun nextWordTableMatchesTheDictionary() {
        assertNotNull(next)
        assertNull(NextWords.load(File(dir, "hi_Latn.next.bin").inputStream(), dict.crc xor 1))
        assertTrue(dict.size < 65_535)
    }

    @Test fun hasHinglishAndEnglishWords() {
        for (w in listOf("kya", "hai", "nahi", "bhai", "mujhe", "aap", "bahut", "accha", "the", "hello", "keyboard")) {
            assertTrue("$w is missing", dict.indexOf(w) >= 0)
        }
    }

    @Test fun knowsCommonChatSpellings() {
        for (w in listOf("nhi", "kyu", "bnane", "plz", "kha")) assertTrue("$w is missing", dict.indexOf(w) >= 0)
    }

    @Test fun leavesHinglishWordsAlone() {
        for (w in listOf("kya", "hai", "nahi", "bhai", "mujhe", "karna", "theek", "yaar", "kal", "bahut")) {
            val r = suggester.suggest(w)
            assertTrue("$w should count as a word", r.typedValid)
            assertNull("$w must not be corrected to ${r.autocorrect}", r.autocorrect)
        }
    }

    @Test fun fixesATypoInAHinglishWord() {
        assertEquals("bahut", suggester.suggest("bahtu").autocorrect)
        assertEquals("mujhe", suggester.suggest("mujeh").autocorrect)
    }

    @Test fun suggestsHinglishFollowers() {
        fun follows(prev: String, word: String) = next!!.follow(dict.indexOf(prev)).contains(dict.indexOf(word))
        assertTrue("kya hai", follows("kya", "hai"))
        assertTrue("thank you", follows("thank", "you"))
    }

    @Test fun abuseIsNeverSuggested() {
        for (w in listOf("bhosdike", "madarchod", "chutiya")) {
            val i = dict.indexOf(w)
            if (i < 0) continue
            val r = suggester.suggest(w.dropLast(1))
            assertFalse("$w offered for ${w.dropLast(1)}", r.items.any { it.equals(w, true) })
        }
    }

    @Test fun glideWorksOnTheMergedList() {
        val m = GlideMatcher(dict, next)
        val p = Qwerty.clean("kaise")
        val out = m.match(p.xs, p.ys, p.n, Qwerty.geometry).map { it.lowercase() }
        assertTrue("kaise not in $out", "kaise" in out)
    }
}
