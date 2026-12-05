package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.EmojiWords
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The emoji the bar offers for the word being typed: which words, and what tapping it does. */
class EmojiSuggestTest {
    private companion object {
        val real: EmojiIndex = EmojiIndex.parse(File("src/main/assets/emoji/emoji.tsv").readLines().asSequence()) { true }
        val small = EmojiIndex(listOf(listOf(
            Emoji("😀", "grinning face", "happy|smile|joy", emptyList()),
            Emoji("😂", "face with tears of joy", "laugh|lol", emptyList()),
            Emoji("❤️", "red heart", "love|valentine", emptyList()),
        )))
    }

    @Test fun everyCuratedNameIsInTheShippedData() {
        val names = real.groups.flatten().map { it.name.lowercase() }.toSet()
        val missing = EmojiWords.CURATED.filterValues { it !in names }
        assertTrue("names not in emoji.tsv: $missing", missing.isEmpty())
    }

    @Test fun namesAndEverydayWordsFindTheirEmoji() {
        assertEquals("🍕", real.forWord("pizza")?.char)
        assertEquals("🚀", real.forWord("rocket")?.char)
        assertEquals("❤️", real.forWord("love")?.char)
        assertEquals("😂", real.forWord("lol")?.char)
        assertEquals("🙏", real.forWord("Thanks")?.char)
        assertEquals("🐱", real.forWord("cats")?.char)
        assertEquals("🇮🇳", real.forWord("india")?.char)
        assertEquals("🎂", real.forWord("birthday")?.char)
    }

    @Test fun buttonsArrowsAndPlainEnglishAreNeverOffered() {
        for (w in listOf("back", "new", "top", "end", "soon", "free", "up", "on", "the", "is", "pick", "link", "hole", "person", "a", ""))
            assertNull("'$w' should not suggest an emoji", real.forWord(w))
    }

    @Test fun onlyWholeWordsCount() {
        assertNull(real.forWord("pizz"))
        assertNull(real.forWord("lov"))
        assertNull(real.forWord("lovely"))
    }

    @Test fun shorterNamesRankFirstAmongEqualMatches() {
        val names = real.search("cat", 12).map { it.name.lowercase() }
        assertEquals("cat", names[0])
        assertEquals("cat face", names[1])
        assertTrue(names.indexOf("cat face") < names.indexOf("cat with tears of joy"))
    }

    // ---- in the controller

    private val editor = FakeEditor()
    private val ui = FakeUi()
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val controller = InputController(
        editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { small }, user, SyncScheduler(), { 1_000L }, TextReplacements(null),
    )
    private val on = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, emojiSuggest = true)
    private val picked = ArrayList<String>()

    private fun open(config: FieldConfig) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
        controller.emojiPicked = { picked += it }
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    @Test fun theRightSlotOffersTheEmojiOnceTheWordIsWhole() {
        open(on)
        type("lov")
        assertTrue(ui.bar[2] != "❤️")
        type("e")
        assertEquals("❤️", ui.bar[2])
    }

    @Test fun tappingItSwapsTheWordForTheEmojiAndAsksForNothingMore() {
        open(on)
        type("so love")
        controller.onSuggestion(2)
        assertEquals("so ❤️ ", editor.text.toString())
        assertEquals(listOf("❤️"), picked)
        assertNull(ui.bar[2]?.takeIf { it == "❤️" })
    }

    @Test fun theWordItselfIsNeverLearnedFromTheTap() {
        open(on)
        type("love")
        controller.onSuggestion(2)
        assertEquals("❤️ ", editor.text.toString())
        assertEquals(0, user.count("love"))
    }

    @Test fun offWhenTheFieldSaysNo() {
        open(on.copy(emojiSuggest = false))
        type("love")
        assertTrue(ui.bar[2] != "❤️")
    }

    @Test fun spaceStillTypesTheWordNotTheEmoji() {
        open(on)
        type("love ")
        assertEquals("love ", editor.text.toString())
        assertTrue(picked.isEmpty())
    }

    // ---- the search box

    @Test fun openingTheSearchShowsTheRecentEmoji() {
        open(on)
        controller.recentEmoji = { listOf("😀", "❤️") }
        controller.onEmojiSearch(true)
        assertTrue(ui.searching)
        assertEquals(listOf("😀", "❤️"), ui.matches)
    }

    @Test fun typingFindsByNameKeywordAndPlural() {
        open(on)
        controller.onEmojiSearch(true)
        controller.onText("l"); controller.onText("o"); controller.onText("l")
        assertEquals(listOf("😂"), ui.matches)
        repeat(3) { controller.onDelete(false) }
        for (c in "hearts") controller.onText(c.toString())
        assertEquals(listOf("❤️"), ui.matches)
    }

    @Test fun nothingFoundIsAnEmptyList() {
        open(on)
        controller.onEmojiSearch(true)
        for (c in "zzzz") controller.onText(c.toString())
        assertEquals("zzzz", ui.query)
        assertTrue(ui.matches.isEmpty())
    }

    @Test fun clearingTheBoxBringsTheRecentsBack() {
        open(on)
        controller.recentEmoji = { listOf("😀") }
        controller.onEmojiSearch(true)
        controller.onText("l")
        assertTrue(ui.matches.isEmpty() || ui.matches != listOf("😀"))
        controller.onDelete(false)
        assertEquals(listOf("😀"), ui.matches)
        assertTrue(ui.searching)
    }

    @Test fun pickingAMatchKeepsTheSearchOpenForTheNextOne() {
        open(on)
        controller.onEmojiSearch(true)
        for (c in "love") controller.onText(c.toString())
        assertEquals("❤️", controller.onEmojiResult(0))
        assertEquals("❤️", editor.text.toString())
        assertTrue(ui.searching)
        assertEquals("love", ui.query)
    }
}
