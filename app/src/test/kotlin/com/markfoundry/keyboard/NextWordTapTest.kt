package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A next-word guess tapped with no word begun: it gets a space of its own when it would stick to what is before it. */
class NextWordTapTest {
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val sync = SyncScheduler()
    private lateinit var controller: InputController
    private val field = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0)

    @Before fun setUp() {
        controller = InputController(editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { null }, user, sync, { now })
        controller.startInput(field, 0, 0)
    }

    private fun type(s: String) {
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    /** Taps the middle guess and returns it. */
    private fun tap(): String {
        val guess = ui.bar[1]!!
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        return guess
    }

    private fun text() = editor.text.toString()

    @Test fun afterACommaTheGuessGetsASpaceFirst() {
        type("hello,")
        val guess = tap()
        assertEquals("hello, $guess ", text())
    }

    @Test fun afterAClosingQuoteTheGuessGetsASpaceFirst() {
        type("“hello”")
        val guess = tap()
        assertEquals("“hello” $guess ", text())
    }

    /** Smart punctuation is off here, so the quotes stay straight: one that follows a word closed it. */
    @Test fun afterAClosingStraightQuoteTheGuessGetsASpaceFirst() {
        type("\"Hello\"")
        val guess = tap()
        assertEquals("\"Hello\" $guess ", text())
        type("teh ")
        assertEquals("\"Hello\" $guess the ", text())
    }

    @Test fun afterAClosingStraightQuoteAGlidedWordGetsASpaceFirst() {
        type("\"Hello\"")
        val p = Qwerty.clean("world")
        controller.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
        assertEquals("\"Hello\" world ", text())
    }

    @Test fun aStraightQuoteAfterASpaceOrAnOpenerIsOpeningAndTakesNoSpace() {
        for (lead in listOf("say \"", "(\"", "say '", "“'", "\n\"")) {
            editor.text.setLength(0); editor.cursor = 0
            controller.startInput(field, 0, 0)
            type(lead)
            val guess = tap()
            assertEquals("$lead$guess ", text())
        }
    }

    @Test fun aStraightQuoteAfterPunctuationClosedSomethingAndTakesASpace() {
        type("\"Really?\"")
        val guess = tap()
        assertEquals("\"Really?\" $guess ", text())
    }

    @Test fun afterAPastedLetterTheGuessGetsASpaceFirst() {
        controller.pasteClip("hello")
        val guess = tap()
        assertEquals("hello $guess ", text())
    }

    @Test fun afterASpaceThereIsNoSecondSpace() {
        type("hello ")
        val guess = tap()
        assertEquals("hello $guess ", text())
    }

    @Test fun atTheStartOfTheFieldThereIsNoSpace() {
        val guess = tap()
        assertEquals("$guess ", text())
    }

    @Test fun afterAnOpeningBracketOrQuoteThereIsNoSpace() {
        for (open in listOf("(", "[", "“", "\"", "'")) {
            editor.text.setLength(0); editor.cursor = 0
            controller.startInput(field, 0, 0)
            type(open)
            val guess = tap()
            assertEquals("$open$guess ", text())
        }
    }

    @Test fun afterANewLineThereIsNoSpace() {
        type("hello")
        controller.onReturn()
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        val guess = tap()
        assertEquals("hello\n$guess ", text())
    }

    @Test fun aGuessThatCompletesAWordBeingTypedStillReplacesItWithNoExtraSpace() {
        type("hello, wor")
        val guess = tap()
        assertEquals("hello, $guess ", text())
    }

    @Test fun twoGuessesInARowAreOneSpaceApart() {
        type("hello,")
        val first = tap()
        val second = tap()
        assertEquals("hello, $first $second ", text())
    }

    @Test fun theSpaceIsCountedSoTheNextKeyIsStillOurs() {
        type("hello,")
        val guess = tap()
        type("teh ")
        assertEquals("hello, $guess the ", text())
    }
}
