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
        assertNotNull(NextWords.load(File(dir, "hi_Latn.next.bin").inputStream(), dict.crc, dict.size))
        assertNull(NextWords.load(File(dir, "hi_Latn.next.bin").inputStream(), dict.crc xor 1))
    }

    /** Word ids were 16 bits until KBN2, which capped the merged list and dropped 2,034 English words. */
    @Test fun keepsEveryEnglishWord() {
        val en = Assets.dict
        val missing = (0 until en.size).map { en.key(it) }.filter { dict.indexOf(it) < 0 }
        assertTrue("${missing.size} English words missing, e.g. ${missing.take(10)}", missing.isEmpty())
        assertTrue(dict.size > 65_535)
        for (w in listOf("unpacked", "touchpad", "timezone", "enchant")) assertTrue("$w is missing", dict.indexOf(w) >= 0)
    }

    @Test fun followersWorkForWordsPastSixteenBits() {
        val high = (65_536 until dict.size).firstOrNull { next!!.follow(it).isNotEmpty() }
        assertNotNull("no word past id 65,535 has followers", high)
        for (id in next!!.follow(high!!)) assertTrue(id in 0 until dict.size)
    }

    /** Typed in Hinglish mode, English typos are fixed about as often as in English mode. */
    @Test fun englishTyposAreFixedNearlyAsWellAsInEnglish() {
        val sample = CorrectionBench.sample().filter { ' ' !in it.target }
        val english = CorrectionBench.score("english", Suggester(Assets.dict, Assets.whitelist, UserWords(null), Assets.next), sample)
        val hinglish = CorrectionBench.score("hinglish", suggester, sample)
        println("typo sample: $english\ntypo sample: $hinglish")
        assertTrue("$hinglish vs $english", (english.fixed - hinglish.fixed) * 100 <= 5 * sample.size)
    }

    /** English typos the comments are full of are not Hinglish words. "teh" stays: annotators kept it as a word. */
    @Test fun commonEnglishTyposAreNotWords() {
        for (w in listOf("dont", "im", "alot", "definately", "thats", "whats", "helo", "thankyou", "goverment")) {
            assertFalse("$w is a word", suggester.suggest(w).typedValid)
        }
        assertEquals("don't", suggester.suggest("dont").autocorrect)
        assertEquals("thank" to "you", suggester.suggest("thankyou").split)
        assertNull("un is Hinglish (un logon), not a slip for in", suggester.suggest("un").autocorrect)
    }

    @Test fun englishWordsAreLeftAlone() {
        val en = Assets.dict
        val words = (0 until en.size step 23).filter { !en.isOffensive(it) }.map { en.key(it) } +
            CorrectionBench.guard().filter { en.indexOf(it.lowercase()) >= 0 }
        val changed = CorrectionBench.overCorrections(suggester, words)
        assertTrue("${changed.size} English words changed: ${changed.take(20)}", changed.isEmpty())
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
        // Most Hinglish words are rare in the merged list ("zabardasti" is 75 of 255); that is no reason to leave a slip.
        for ((typo, word) in listOf("zabardsati" to "zabardasti", "shaandsr" to "shaandar", "dekhinga" to "dekhunga")) assertEquals(word, suggester.suggest(typo).autocorrect)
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

    /** Names the annotators capitalise get a capital; English names that are Hinglish words ("Maine", "Sir") do not. */
    @Test fun capitalisesNamesButNotHinglishWords() {
        for ((typed, name) in listOf("india" to "India", "delhi" to "Delhi", "modi" to "Modi", "monday" to "Monday")) {
            assertEquals(typed, name, suggester.suggest(typed).autocorrect)
        }
        for (w in listOf("kal", "sab", "sir", "maine", "karna", "jo", "matlab", "ko", "rha", "kia", "agr", "god")) {
            val r = suggester.suggest(w)
            assertNull("$w -> ${r.autocorrect}", r.autocorrect)
            assertEquals(w, r.items.first())
        }
    }
}
