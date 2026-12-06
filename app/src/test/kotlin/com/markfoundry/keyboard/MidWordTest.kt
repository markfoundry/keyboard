package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The cursor inside a word, or right before one: the part before the cursor is never corrected, replaced or completed. */
class MidWordTest {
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
    }

    private fun open(text: String, at: Int, restarting: Boolean = false) {
        editor.text.setLength(0); editor.text.append(text); editor.cursor = at
        editor.dropUpdates()
        controller.startInput(field, at, at, restarting)
    }

    private fun type(s: String) {
        for (ch in s) {
            now += 120
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    private fun barIsEmpty() = ui.bar.all { it == null }

    @Test fun spaceInsideAWordDoesNotAutocorrectThePartBeforeIt() {
        open("tehran", 3)
        type(" ")
        assertEquals("teh ran", editor.text.toString())
    }

    @Test fun punctuationInsideAWordDoesNotAutocorrectThePartBeforeIt() {
        open("tehran", 3)
        type(",")
        assertEquals("teh,ran", editor.text.toString())
    }

    @Test fun theBarOffersNothingInsideAWordAndATapChangesNothing() {
        open("hello", 3)
        assertEquals("no completions of \"hel\"", true, barIsEmpty())
        for (slot in 0..2) controller.onSuggestion(slot)
        assertEquals("hello", editor.text.toString())
    }

    @Test fun aLetterTypedInsideAWordGoesInWhereTheCursorIs() {
        open("hello", 3)
        type("p")
        assertEquals("helplo", editor.text.toString())
        assertEquals(true, barIsEmpty())
        type(" ")
        assertEquals("help lo", editor.text.toString())
    }

    @Test fun theFragmentBeforeTheCursorIsNotLearned() {
        open("zxqvran", 4)
        type(" ")
        open("zxqvran", 4)
        type(" ")
        assertEquals(false, user.isKnown("zxqv"))
    }

    @Test fun aWordTypedRightBeforeAnotherIsLeftAsTyped() {
        open("hello", 0)
        type("teh")
        assertEquals(true, barIsEmpty())
        type(" ")
        assertEquals("teh hello", editor.text.toString())
    }

    @Test fun aNextWordTapRightBeforeAWordOnlyInserts() {
        open("I like", 2)
        val guess = ui.bar[1]
        assertNotNull("guesses stay while nothing is typed", guess)
        controller.onSuggestion(1)
        assertEquals("I $guess like", editor.text.toString())
    }

    @Test fun atTheEndOfAWordCorrectionAndCompletionsWorkAsBefore() {
        open("so teh", 6)
        assertEquals("the", ui.bar[1])
        type(" ")
        assertEquals("so the ", editor.text.toString())
    }

    @Test fun anApostropheInsideAWordCountsAsTheWordGoingOn() {
        open("teh's", 3)
        type(" ")
        assertEquals("teh 's", editor.text.toString())
    }

    @Test fun aSpaceAfterTheCursorIsTheEndOfTheWord() {
        open("so teh world", 6)
        type(" ")
        assertEquals("so the  world", editor.text.toString())
    }

    @Test fun inputRestartingInTheSameFieldStillKnowsItIsInsideAWord() {
        open("tehran", 3)
        controller.startInput(field, 3, 3, restarting = true)
        assertEquals(true, barIsEmpty())
        type(" ")
        assertEquals("teh ran", editor.text.toString())
    }

    @Test fun afterARestartWithTheCursorAtTheEndCorrectionIsBack() {
        open("tehran", 3)
        editor.text.setLength(0); editor.text.append("so teh"); editor.cursor = 6
        controller.startInput(field, 6, 6, restarting = true)
        type(" ")
        assertEquals("so the ", editor.text.toString())
    }

    @Test fun movingTheCursorIntoAWordClearsTheBarAndOutOfItBringsItBack() {
        open("so teh", 6)
        assertEquals("the", ui.bar[1])
        editor.text.append("ran")
        editor.userMovesCursor(6)
        // The same position, but the app changed the text after it and says so with a selection report.
        controller.onUpdateSelection(5, 5)
        controller.onUpdateSelection(6, 6)
        assertEquals(true, barIsEmpty())
        assertNull(ui.bar[1])
        editor.userMovesCursor(9)
        controller.onUpdateSelection(9, 9)
        type(" ")
        assertEquals("so Tehran ", editor.text.toString())
    }

    /** An app that completes the word itself puts letters after the cursor and reports nothing: the pause check sees them. */
    @Test fun lettersTheAppAddsAfterTheCursorAreNoticedOnceTypingPauses() {
        open("so te", 5)
        type("h")
        assertEquals("the", ui.bar[1])
        editor.text.append("ran")
        now += 1_000
        sync.runDelayed()
        assertEquals(true, barIsEmpty())
        type(" ")
        assertEquals("so teh ran", editor.text.toString())
    }
}
