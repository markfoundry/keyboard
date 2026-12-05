package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.NextWords
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** A KBN2 table: [entries] are (prev, next1, next2, next3) with -1 for none, [names] the ids flagged as names. */
    private fun table(crc: Int, entries: List<IntArray>, names: IntArray = IntArray(0), nameBytes: Int = 0, magic: String = "KBN2"): ByteArray {
        val b = ByteBuffer.allocate(16 + entries.size * 16 + nameBytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put(magic.toByteArray()).putInt(crc).putInt(entries.size).putInt(nameBytes)
        for (e in entries) for (x in e) b.putInt(if (x == -1) NextWords.START else x)
        val bits = ByteArray(nameBytes)
        for (id in names) bits[id ushr 3] = (bits[id ushr 3].toInt() or (1 shl (id and 7))).toByte()
        return b.put(bits).array()
    }

    @Test fun idsAboveSixteenBitsRoundTrip() {
        val bytes = table(7, listOf(intArrayOf(5, 70_000, 80_000, -1), intArrayOf(70_000, 1, 2, 3), intArrayOf(NextWords.START, 65_536, -1, -1)), intArrayOf(70_001), 90_000 / 8)
        val t = NextWords.load(bytes.inputStream(), 7, 90_000)!!
        assertArrayEquals(intArrayOf(70_000, 80_000), t.follow(5))
        assertArrayEquals(intArrayOf(1, 2, 3), t.follow(70_000))
        assertArrayEquals(intArrayOf(65_536), t.startFollowers())
        assertEquals(0, t.follow(70_000 and 0xFFFF).size) // no 16-bit wrap-around
        assertTrue(t.isName(70_001))
        assertFalse(t.isName(70_000))
        assertFalse(t.isName(-1))
        assertFalse(t.isName(1_000_000))
    }

    @Test fun refusesIdsOutsideTheDictionaryAndBrokenTables() {
        val entries = listOf(intArrayOf(5, 70_000, 80_000, -1))
        assertNotNull(NextWords.load(table(7, entries).inputStream(), 7))
        assertNull(NextWords.load(table(7, entries).inputStream(), 7, 75_000)) // 80,000 is past the end
        assertNull(NextWords.load(table(7, listOf(intArrayOf(9, 1, -1, -1), intArrayOf(5, 1, -1, -1))).inputStream(), 7)) // unsorted
        assertNull(NextWords.load(table(7, listOf(intArrayOf(5, Int.MIN_VALUE, -1, -1))).inputStream(), 7)) // past 2^31
        assertNull(NextWords.load(table(7, entries, nameBytes = 4).copyOf(34).inputStream(), 7)) // names cut off
        assertNull(NextWords.load(table(7, entries).copyOf(24).inputStream(), 7)) // entries cut off
        assertNull(NextWords.load(table(7, entries, magic = "KBN1").inputStream(), 7)) // the old 16-bit format
    }

    @Test fun shippedTableIsCheckedAgainstTheDictionarySize() {
        assertNotNull(NextWords.load(file.inputStream(), dict.crc, dict.size))
    }
}
