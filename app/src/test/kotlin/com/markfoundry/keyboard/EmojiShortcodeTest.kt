package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.EmojiAliases
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ":eyes" in the bar and ":fire:" typed whole: which emoji they find, where they count, and what a tap or a space does. */
class EmojiShortcodeTest {
    private companion object {
        val real: EmojiIndex = EmojiIndex.parse(File("src/main/assets/emoji/emoji.tsv").readLines().asSequence()) { true }
    }

    // ------------------------------------------------------------------ the index

    @Test fun everyAliasPointsAtAnEmojiInTheShippedData() {
        val missing = EmojiAliases.NAMES.filterValues { name -> real.groups.flatten().none { it.name.lowercase() == name } }
        assertTrue("alias targets not in emoji.tsv: $missing", missing.isEmpty())
    }

    @Test fun aWholeNameOrAnAliasIsExact() {
        assertEquals("🔥", real.exact("fire")?.char)
        assertEquals("👀", real.exact("eyes")?.char)
        assertEquals("👍", real.exact("thumbs_up")?.char)
        assertEquals("👍", real.exact("thumbsup")?.char)
        assertEquals("😂", real.exact("LOL")?.char)
        assertEquals("💯", real.exact("100")?.char)
        assertNull(real.exact("smi"))
        assertNull(real.exact("fir"))
    }

    @Test fun theExactEmojiComesFirstThenTheBestMatches() {
        val smile = real.shortcode("smile", 3).map { it.char }
        assertEquals("😄", smile[0])
        assertEquals(3, smile.size)
        assertEquals(smile.size, smile.toSet().size)
        assertEquals("👀", real.shortcode("eyes", 3)[0].char)
        assertEquals("👍", real.shortcode("thumbs_up", 3)[0].char)
        assertTrue(real.shortcode("zzzzqq", 3).isEmpty())
    }

    // ------------------------------------------------------------------ in the controller

    private var now = 1_000L
    private var lang: LanguageSpec = Languages.ENGLISH
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private val user = UserWords(null)
    private var engine = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val controller = InputController(
        editor, ui, { engine }, { GlideMatcher(Assets.dict, Assets.next) }, { real }, { user }, SyncScheduler(), { now }, TextReplacements(null), { lang },
    )
    private val on = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, emojiShortcode = true)
    private val picked = ArrayList<String>()

    private fun open(config: FieldConfig = on) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
        controller.emojiPicked = { picked += it }
    }

    private fun type(s: String) {
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    private fun delete(times: Int) {
        repeat(times) {
            now += 120
            controller.onDelete(false)
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    private fun text() = editor.text.toString()

    /** Every slot is a word or empty: no emoji in the bar. */
    private fun noEmoji() = ui.bar.all { it == null || it.any(Char::isLetter) }

    @Test fun theBarShowsTheBestMatchInTheMiddleOnceTwoLettersFollowTheColon() {
        open()
        type(":e")
        assertTrue("one letter is not a shortcode yet: ${ui.bar.toList()}", noEmoji())
        type("yes")
        assertEquals("👀", ui.bar[1])
        assertEquals(":eyes", text())
    }

    @Test fun threeMatchesFillTheThreeSlots() {
        open()
        type(":heart")
        assertEquals("❤️", ui.bar[1])
        assertNotNull(ui.bar[0])
        assertNotNull(ui.bar[2])
        assertTrue(ui.bar.toSet().size == 3)
    }

    @Test fun tappingAMatchSwapsTheColonAndTheWordForTheEmoji() {
        open()
        type("so :eyes")
        controller.onSuggestion(1)
        assertEquals("so 👀 ", text())
        assertEquals(listOf("👀"), picked)
        type("ok")
        assertEquals("so 👀 ok", text())
    }

    @Test fun anySlotCanBeTapped() {
        open()
        type(":heart")
        val left = ui.bar[0]!!
        controller.onSuggestion(0)
        assertEquals("$left ", text())
        assertEquals(listOf(left), picked)
    }

    @Test fun worksAtTheStartOfTheFieldAfterANewLineAndAfterABracket() {
        open(); type(":fire"); assertEquals("🔥", ui.bar[1])
        open(); type("hi\n:fire"); assertEquals("🔥", ui.bar[1])
        open(); type("(:fire"); assertEquals("🔥", ui.bar[1])
        controller.onSuggestion(1)
        assertEquals("(🔥 ", text())
    }

    @Test fun aColonInsideOtherTextIsNotAShortcode() {
        for (s in listOf("at 10:30", "a:fire", "http:fire", "Note:eyes", "12:eyes", "ok,:fire", "wow!:eyes", "a.b:eyes")) {
            open()
            type(s)
            assertTrue("'$s' showed ${ui.bar.toList()}", ui.bar.none { it == "🔥" || it == "👀" })
            assertEquals(s, text())
        }
    }

    @Test fun smileysAndSingleLettersAreLeftAlone() {
        open()
        type(":)")
        assertEquals(":)", text())
        open()
        type(":D")
        assertEquals(":D", text())
        assertTrue(ui.bar.none { it == "😀" })
    }

    @Test fun spaceKeepsTheShortcodeAsTypedNeitherCorrectedNorLearned() {
        open()
        type("teh ")
        assertEquals("the ", text()) // the same slip in plain text is corrected, so the next check means something
        open()
        type(":teh ")
        assertEquals(":teh ", text())
        assertEquals(0, user.count("teh"))
    }

    @Test fun aClosingColonTypesTheEmojiWhenTheNameIsExact() {
        open(); type(":fire:"); assertEquals("🔥 ", text()); assertEquals(listOf("🔥"), picked)
        open(); type("ok :lol:"); assertEquals("ok 😂 ", text())
        open(); type(":thumbs_up:"); assertEquals("👍 ", text())
        open(); type(":100:"); assertEquals("💯 ", text())
    }

    @Test fun aClosedShortcodeGivesTheLettersBack() {
        open()
        type(":fire:")
        assertEquals("the colon is typed on the numbers page", 1, ui.lettersAgainCount)
        open()
        type(":fire")
        controller.onSuggestion(1)
        assertEquals("a tap in the bar is typed from the letters page", 1, ui.lettersAgainCount)
        open()
        type(":smi:")
        assertEquals("a colon that closes nothing keeps the page", 1, ui.lettersAgainCount)
    }

    @Test fun aClosingColonAfterAnInexactNameIsJustAColon() {
        open()
        type(":smi:")
        assertEquals(":smi:", text())
        assertTrue(picked.isEmpty())
        open()
        type("a:fire:")
        assertEquals("a:fire:", text())
    }

    @Test fun backspacingToTheColonKeepsTheShortcodeOpen() {
        open()
        type(":eyes")
        delete(4)
        assertEquals(":", text())
        type("eyes")
        assertEquals("👀", ui.bar[1])
        controller.onSuggestion(1)
        assertEquals("👀 ", text())
    }

    @Test fun backspacingOverTheColonEndsIt() {
        open()
        type(":eyes")
        delete(5)
        assertEquals("", text())
        type("eyes")
        assertTrue("no colon, no shortcode: ${ui.bar.toList()}", ui.bar.none { it == "👀" })
    }

    @Test fun punctuationEndsIt() {
        open()
        type(":eyes,")
        assertTrue(ui.bar.none { it == "👀" })
        type("fire")
        assertTrue(ui.bar.none { it == "🔥" })
    }

    @Test fun aTapOnAStaleBarChangesNothing() {
        open()
        type("so :eyes")
        assertEquals("👀", ui.bar[1])
        editor.text.setLength(0); editor.text.append("zz eyes"); editor.cursor = 7 // the app rewrote the field without a word
        controller.onSuggestion(1)
        assertEquals("zz eyes", text())
        assertTrue(picked.isEmpty())
    }

    @Test fun offWhenTheSwitchIsOff() {
        open(on.copy(emojiShortcode = false))
        type(":eyes")
        assertTrue(ui.bar.none { it == "👀" })
        open(on.copy(emojiShortcode = false))
        type(":fire:")
        assertEquals(":fire:", text())
    }

    @Test fun aFieldWhereWordsAreNotFollowedIsNeverReadForIt() {
        open(FieldConfig.PLAIN.copy(emojiShortcode = true))
        val before = editor.reads
        type(":eyes:")
        assertEquals(":eyes:", text())
        assertEquals("a field the keyboard does not follow is not read", before, editor.reads)
    }

    @Test fun typingProseReadsNoMoreThanWithTheSwitchOff() {
        val prose = "hello world, how are you? fine: thanks 10:30 (ok) "
        open(on.copy(emojiShortcode = false))
        var mark = editor.reads
        type(prose)
        val without = editor.reads - mark
        open()
        mark = editor.reads
        type(prose)
        assertEquals(without, editor.reads - mark)
    }

    @Test fun worksWhateverTheKeyboardLanguage() {
        lang = Languages.byId("de")
        engine = Suggester(Fixtures.wordList("und" to 230, "ich" to 220), emptyMap(), user, null, lang)
        open()
        type(":eyes")
        assertEquals("👀", ui.bar[1])
        controller.onSuggestion(1)
        assertEquals("👀 ", text())
    }

    @Test fun aColonAlreadyInTheFieldOpensItWhenTheFieldIsOpened() {
        editor.text.setLength(0); editor.text.append("so :ey"); editor.cursor = 6
        controller.startInput(on, 6, 6)
        type("es")
        assertEquals("👀", ui.bar[1])
    }

    @Test fun aCursorInsideTheWordMakesNoShortcode() {
        editor.text.setLength(0); editor.text.append(":fire"); editor.cursor = 3
        controller.startInput(on, 3, 3) // ":fi|re"
        assertTrue("nothing offered inside a word: ${ui.bar.toList()}", noEmoji())
        controller.onSuggestion(1)
        assertEquals(":fire", text())
        type(":")
        assertEquals(":fi:re", text())
        assertTrue(picked.isEmpty())
    }

    @Test fun theNextShortcodeStartsFresh() {
        open()
        type(":eyes")
        controller.onSuggestion(1)
        type(":fire")
        assertEquals("👀 :fire", text())
        assertEquals("🔥", ui.bar[1])
    }
}
