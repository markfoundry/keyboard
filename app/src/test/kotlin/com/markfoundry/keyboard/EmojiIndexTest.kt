package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.EmojiIndex
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiIndexTest {
    private val sample = sequenceOf(
        "0\t😀\tgrinning face\tface|smile|happy\t",
        "0\t😂\tface with tears of joy\tlaugh|lol|tear\t",
        "0\t👍\tthumbs up\tyes|approve\t👍🏻 👍🏼 👍🏽 👍🏾 👍🏿",
        "1\t🐶\tdog face\tpet|puppy\t",
        "5\t❤️\tred heart\tlove|valentine\t",
        "garbage line",
        "9\t😀\tout of range group\t\t",
    )
    private val index = EmojiIndex.parse(sample) { true }

    @Test fun parsesGroupsAndSkipsBadLines() {
        assertEquals(EmojiIndex.GROUP_COUNT, index.groups.size)
        assertEquals(3, index.groups[0].size)
        assertEquals(1, index.groups[1].size)
        assertEquals(1, index.groups[5].size)
    }

    @Test fun keepsSkinToneFormsOnlyWhenAllAreDrawable() {
        assertEquals(5, index.groups[0][2].variants.size)
        val partial = EmojiIndex.parse(sample) { it != "👍🏿" }
        assertEquals(0, partial.groups[0].last().variants.size)
    }

    @Test fun dropsEmojiThePhoneCannotDraw() {
        val limited = EmojiIndex.parse(sample) { it != "🐶" }
        assertEquals(0, limited.groups[1].size)
    }

    @Test fun searchMatchesNamesAndKeywords() {
        assertEquals("😀", index.search("grin").first().char)
        assertEquals("😂", index.search("lol").first().char)
        assertEquals("❤️", index.search("love").first().char)
        assertEquals("👍", index.search("approve").first().char)
    }

    @Test fun everyWordTypedMustMatch() {
        assertEquals(listOf("😂"), index.search("face joy").map { it.char })
        assertTrue(index.search("face zzz").isEmpty())
    }

    @Test fun aNameThatStartsWithTheQueryRanksFirst() {
        // Three names contain "face", but only one starts with it, so it wins even though it is not first in the list.
        assertEquals(3, index.search("face").size)
        assertEquals("😂", index.search("face").first().char)
    }

    @Test fun keywordOnlyMatchesAreFound() {
        assertEquals(listOf("😀"), index.search("smile").map { it.char })
    }

    @Test fun emptyQueryFindsNothing() {
        assertTrue(index.search("").isEmpty())
        assertTrue(index.search("   ").isEmpty())
    }

    @Test fun theShippedFileParsesIntoEveryGroup() {
        val lines = File("src/main/assets/emoji/emoji.tsv").readLines().asSequence()
        val all = EmojiIndex.parse(lines) { true }
        for ((g, list) in all.groups.withIndex()) assertTrue("group $g has ${list.size}", list.size > 50)
        assertTrue(all.search("heart").isNotEmpty())
        assertTrue(all.search("pizza").isNotEmpty())
        assertTrue(all.search("thumbs up").any { it.variants.size == 5 })
    }
}
