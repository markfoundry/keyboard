package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.NextWords
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextWordsTest {
    private val dict = Assets.dict
    private val file = File("src/main/assets/dict/en_US.next.bin")

    @Test fun loadsWhenBuiltForThisDictionary() {
        assertNotNull(NextWords.load(file.inputStream(), dict.crc))
    }

    @Test fun refusesATableBuiltForAnotherDictionary() {
        assertNull(NextWords.load(file.inputStream(), dict.crc xor 1))
    }

    @Test fun refusesFilesThatAreNotATable() {
        assertNull(NextWords.load(ByteArray(64).inputStream(), dict.crc))
        assertNull(NextWords.load(ByteArray(3).inputStream(), dict.crc))
    }

    @Test fun refusesATruncatedTable() {
        val bytes = file.readBytes()
        assertNull(NextWords.load(bytes.copyOf(bytes.size / 2).inputStream(), dict.crc))
    }

    @Test fun commonPairsAreThere() {
        val next = Assets.next
        fun follows(prev: String, word: String) = next.follow(dict.indexOf(prev)).contains(dict.indexOf(word))
        assertTrue("thank you", follows("thank", "you"))
        assertTrue("going to", follows("going", "to"))
        assertTrue("want to", follows("want", "to"))
    }

    @Test fun anUnknownWordHasNoFollowers() {
        assertEquals(0, Assets.next.follow(-1).size)
        assertEquals(0, Assets.next.follow(dict.indexOf("zzzzqqqq")).size)
    }

    @Test fun sentencesStartWithCommonWords() {
        val starters = Assets.next.startFollowers().map { dict.display(it) }
        assertEquals(starters.toString(), 3, starters.size)
        assertTrue(starters.toString(), starters.any { it == "I" || it == "The" || it == "It" || it == "He" || it == "She" })
    }

    @Test fun followersAreDistinctAndInRange() {
        for (i in 0 until dict.size step 7) {
            val f = Assets.next.follow(i)
            assertTrue(f.size <= 3)
            assertEquals(f.toSet().size, f.size)
            for (id in f) assertTrue(id in 0 until dict.size)
        }
    }
}
