package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserWordsTest {
    private fun tempFile(): File =
        File(System.getProperty("java.io.tmpdir"), "kb-words-${System.nanoTime()}/user_words.txt").apply {
            parentFile?.mkdirs(); parentFile?.deleteOnExit(); deleteOnExit()
        }

    /** Saving runs on the worker thread, where an exception would take the whole keyboard down. */
    @Test fun aFileThatCannotBeWrittenOrReadIsNotACrash() {
        val nowhere = File(System.getProperty("java.io.tmpdir"), "kb-missing-${System.nanoTime()}/user_words.txt")
        val words = UserWords(nowhere)
        words.learn("priyanshu", 2)
        words.save()
        words.clear()
        val dir = File(System.getProperty("java.io.tmpdir"), "kb-dir-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }
        UserWords(dir).load() // a directory where the file should be
        assertTrue(UserWords(nowhere).apply { load() }.count("priyanshu") == 0)
    }

    @Test fun wordsAndPairsSurviveASaveAndLoad() {
        val f = tempFile()
        val a = UserWords(f)
        a.learn("priyanshu", 2)
        a.learn("zorblax")
        repeat(3) { a.noteNext("hello", "priyanshu") }
        a.noteNext("see", "you")
        a.save()
        val b = UserWords(f).apply { load() }
        assertEquals(5, b.count("priyanshu")) // learned twice, then committed three times as a known word
        assertEquals(1, b.count("zorblax"))
        assertTrue(b.isKnown("priyanshu"))
        assertFalse(b.isKnown("zorblax"))
        assertEquals(3, b.pairCount("hello", "priyanshu"))
        assertEquals(listOf("priyanshu"), b.followers("hello"))
        assertEquals(emptyList<String>(), b.followers("see")) // seen once: not yet a pair
        assertFalse(b.isKnown("hello priyanshu")) // a pair is never a word
        assertEquals(listOf("priyanshu" to 5), b.withPrefix("pri", 3))
    }

    @Test fun aFirstVersionFileStillLoads() {
        val f = tempFile()
        f.writeText("priyanshu\t5\nzorblax\t1\nbad line\nhalf\t\n\tnokey\n")
        val w = UserWords(f).apply { load() }
        assertEquals(5, w.count("priyanshu"))
        assertEquals(1, w.count("zorblax"))
        assertEquals(0, w.count("bad line"))
        assertEquals(1, w.known().size)
    }

    @Test fun pairsIgnoreCaseAndAnythingThatIsNotAWord() {
        val w = UserWords(null)
        w.noteNext("Hello", "World")
        w.noteNext("hello", "world")
        assertEquals(2, w.pairCount("hello", "world"))
        w.noteNext("h3llo", "world")
        w.noteNext("hello", "")
        w.noteNext("a b", "c")
        assertEquals(listOf("world"), w.followers("hello"))
        assertEquals(emptyList<String>(), w.followers("h3llo"))
    }

    /** A typo typed twice is valid at first, but not forever: an unused word halves every DECAY_EVERY saves. */
    @Test fun unusedWordsDecayAndAreForgotten() {
        val w = UserWords(null)
        w.learn("teh", 2)
        w.learn("priyanshu", 8)
        w.noteNext("hi", "there"); w.noteNext("hi", "there")
        fun session(used: Boolean) { if (used) w.noteNext("hi", "priyanshu"); w.noteNext("x", "y"); w.save() }
        repeat(UserWords.DECAY_EVERY) { session(false) }
        assertFalse("one period without use: no longer a word", w.isKnown("teh"))
        assertEquals(1, w.count("teh"))
        assertEquals(4, w.count("priyanshu"))
        assertEquals(1, w.pairCount("hi", "there"))
        repeat(UserWords.DECAY_EVERY) { session(false) }
        assertEquals(0, w.count("teh"))
        assertEquals(emptyList<Pair<String, Int>>(), w.withPrefix("te", 3))
        assertEquals(0, w.pairCount("hi", "there"))
        // A word in use keeps its count.
        repeat(3 * UserWords.DECAY_EVERY) { session(it % 50 == 0) }
        assertTrue(w.isKnown("priyanshu"))
    }

    /** The keyboard stops calling learn() once a word is known; committing it is what keeps it alive. */
    @Test fun aKnownWordThatIsOnlyCommittedNeverDecays() {
        val w = UserWords(null)
        w.learn("rohan", 2)
        w.learn("teh")
        repeat(3 * UserWords.DECAY_EVERY) {
            if (it % 100 == 0) { w.noteNext("", "rohan"); w.noteNext("", "teh") }
            w.noteNext("x", "y"); w.save()
        }
        assertTrue(w.isKnown("rohan"))
        assertEquals(0, w.count("teh")) // committing a typo once more does not make it a word
        w.learn("zorblax")
        w.noteNext("the", "zorblax")
        assertFalse(w.isKnown("zorblax"))
    }

    @Test fun decayIsSavedWithTheFile() {
        val f = tempFile()
        val a = UserWords(f)
        a.learn("zorblax", 2)
        repeat(UserWords.DECAY_EVERY - 1) { a.noteNext("x", "y"); a.save() }
        val b = UserWords(f).apply { load() }
        assertTrue(b.isKnown("zorblax"))
        b.noteNext("x", "y"); b.save() // the clock carries on from the file
        assertFalse(b.isKnown("zorblax"))
    }

    @Test fun theLeastUsedWordsAreEvictedFirst() {
        val w = UserWords(null)
        w.learn("keepme", 50)
        for (i in 0 until UserWords.MAX_WORDS) w.learn(word(i), if (i < 100) 1 else 3)
        assertTrue(w.known().size < UserWords.MAX_WORDS)
        assertEquals(50, w.count("keepme"))
        for (i in 0 until 100) assertEquals(0, w.count(word(i))) // the rarest go first
    }

    @Test fun pairsAreCappedToo() {
        val w = UserWords(null)
        repeat(5) { w.noteNext("see", "you") }
        for (i in 0..UserWords.MAX_PAIRS) w.noteNext("w", word(i))
        assertEquals(5, w.pairCount("see", "you"))
        assertTrue((0..UserWords.MAX_PAIRS).count { w.pairCount("w", word(it)) > 0 } < UserWords.MAX_PAIRS)
    }

    @Test fun forgetDropsTheWordAndItsPairs() {
        val w = UserWords(null)
        w.learn("zorblax", 2)
        repeat(2) { w.noteNext("the", "zorblax"); w.noteNext("zorblax", "rocks") }
        val v = w.version
        w.forget("zorblax")
        assertNotEquals(v, w.version)
        assertEquals(0, w.count("zorblax"))
        assertEquals(0, w.pairCount("the", "zorblax"))
        assertEquals(0, w.pairCount("zorblax", "rocks"))
    }

    @Test fun clearDropsPairsToo() {
        val w = UserWords(null)
        repeat(2) { w.noteNext("see", "you") }
        w.clear()
        assertEquals(emptyList<String>(), w.followers("see"))
    }

    /** A pair seen at least twice comes before the next-word table; once is not enough. */
    @Test fun personalPairsLeadTheNextWordPredictions() {
        val user = UserWords(null)
        val s = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
        val before = s.predictNext("thank", false)
        assertEquals("you", before.first())
        user.noteNext("thank", "goodness")
        assertEquals(before, s.predictNext("thank", false))
        user.noteNext("thank", "goodness")
        val after = s.predictNext("thank", false)
        assertEquals(listOf("goodness", "you"), after.take(2))
        assertEquals(3, after.size)
        // A learned word can be a follower; a pair whose word is not a word is not offered.
        repeat(2) { user.noteNext("hi", "zorblax"); user.noteNext("hi", "qqxq") }
        assertTrue(s.predictNext("hi", false).contains("zorblax").not())
        user.learn("zorblax", 2)
        assertEquals("zorblax", s.predictNext("hi", false).first())
        assertFalse(s.predictNext("hi", false).contains("qqxq"))
    }

    @Test fun personalPairsLiftCompletions() {
        val user = UserWords(null)
        val s = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
        user.learn("zorblax", 10)
        user.learn("zorbing", 2)
        assertEquals("zorblax", s.suggest("zorb", "hi").items.first())
        repeat(2) { user.noteNext("hi", "zorbing") }
        assertEquals("zorbing", s.suggest("zorb", "hi").items.first())
        assertEquals("zorblax", s.suggest("zorb", "the").items.first())
        repeat(2) { user.noteNext("thank", "goodness") }
        assertTrue(s.suggest("goo", "thank").items.contains("goodness"))
    }

    private fun word(i: Int): String = "w" + i.toString(26).map { 'a' + it.digitToInt(26) }.joinToString("")
}
