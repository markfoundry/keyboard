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

    /** "_" and "@" are part of a token (user_name, @handle), so a fragment before one is not a word of its own. */
    @Test fun anUnderscoreOrAtSignAfterTheCursorCountsAsTheWordGoingOn() {
        open("teh_x", 3)
        assertEquals(true, barIsEmpty())
        type(" ")
        assertEquals("teh _x", editor.text.toString())
        open("teh@x", 3)
        type(" ")
        assertEquals("teh @x", editor.text.toString())
    }

    /**
     * A guess picked where a space already follows uses that space: none is typed, and the cursor stays against the
     * picked word, where a comma or full stop attaches as usual.
     */
    @Test fun aGuessPickedRightBeforeASpaceUsesThatSpace() {
        open("so teh world", 6)
        assertEquals("the", ui.bar[1])
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("so the world", editor.text.toString())
        assertEquals(6, editor.cursor)
        type(",")
        assertEquals("so the, world", editor.text.toString())
    }

    @Test fun aNextWordGuessPickedRightBeforeASpaceUsesThatSpace() {
        open("I, like", 2)
        val guess = ui.bar[1]
        assertNotNull(guess)
        controller.onSuggestion(1)
        assertEquals("I, $guess like", editor.text.toString())
    }

    @Test fun aGuessPickedAtTheEndOfTheLineStillTypesItsOwnSpace() {
        open("so teh", 6)
        controller.onSuggestion(1)
        assertEquals("so the ", editor.text.toString())
    }

    /** The word typed after a pick in the middle of a line is a word like any other: offered, and corrected on space. */
    private fun typoAfterAPickInTheMiddleOfALine(pause: Boolean) {
        open("so teh world", 6)
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        if (pause) { now += 1_000; sync.runDelayed() }
        type("teh")
        assertEquals("the", ui.bar[1])
        assertEquals("the space the pick left out goes in before the next word", "so the teh world", editor.text.toString())
        type(" ")
        assertEquals("the space typed is a space: the one after the cursor was there already", "so the the  world", editor.text.toString())
    }

    @Test fun theWordTypedAfterAPickInTheMiddleOfALineIsStillCorrected() = typoAfterAPickInTheMiddleOfALine(pause = false)

    @Test fun theWordTypedAPauseAfterAPickInTheMiddleOfALineIsStillCorrected() = typoAfterAPickInTheMiddleOfALine(pause = true)

    /** The B1 failure of the earlier step-over: words typed after a mid-line pick were never learned. */
    @Test fun aWordTypedAfterAPickInTheMiddleOfALineIsLearned() {
        open("so teh world", 6)
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        type("zorblax ")
        assertEquals(1, user.count("zorblax"))
    }

    @Test fun deleteRightAfterAMidLinePickTakesTheLastLetterAndTypesNoSpace() {
        open("so teh world", 6)
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        controller.onDelete(false)
        assertEquals("so th world", editor.text.toString())
        type("e")
        assertEquals("so the world", editor.text.toString())
    }

    @Test fun movingTheCursorAfterAMidLinePickLeavesNoStraySpace() {
        open("so teh world", 6)
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        controller.onCursorMove(-1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        type("x")
        assertEquals("so thxe world", editor.text.toString())
    }

    private fun pickBeforeASpace() {
        open("so teh world", 6)
        controller.onSuggestion(1)
        editor.deliver(controller::onUpdateSelection)
    }

    @Test fun aPasteAfterAMidLinePickTypesTheSpaceItLeftOut() {
        pickBeforeASpace()
        controller.pasteClip("xyz")
        assertEquals("so the xyz world", editor.text.toString())
    }

    @Test fun anEmojiAfterAMidLinePickTypesTheSpaceItLeftOut() {
        pickBeforeASpace()
        controller.onEmoji("😀")
        assertEquals("so the 😀 world", editor.text.toString())
    }

    /** A glide types the space the pick left out, so none is still pending when the next letter comes. */
    @Test fun aGlideAfterAMidLinePickLeavesNoSpacePendingForTheNextLetter() {
        pickBeforeASpace()
        val p = Qwerty.clean("hello")
        controller.onGlideEnd(p.xs, p.ys, p.n, Qwerty.geometry)
        editor.deliver(controller::onUpdateSelection)
        assertEquals("two spaces before world: the known limit", "so the hello  world", editor.text.toString())
        type("x")
        assertEquals("so the hello x world", editor.text.toString())
    }

    /** The app gave no cursor when the field opened, so the pick's own cursor report is not known as ours. */
    @Test fun aMidLinePickWhereTheAppGaveNoCursorStillSpacesTheNextWord() {
        editor.text.setLength(0); editor.text.append("so teh world"); editor.cursor = 6
        editor.dropUpdates()
        controller.startInput(field, -1, -1)
        assertEquals("the", ui.bar[1])
        controller.onSuggestion(1)
        editor.deliver(controller::onUpdateSelection)
        type("x")
        assertEquals("so the x world", editor.text.toString())
    }

    @Test fun twoPicksInARowBeforeASpaceShareThatSpace() {
        open("so teh world", 6)
        controller.onSuggestion(1)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        val next = ui.bar[1]
        assertNotNull(next)
        controller.onSuggestion(1)
        assertEquals("so the $next world", editor.text.toString())
    }

    /** A field that takes less than was sent: the cursor is never moved on the keyboard's own count, so it stays out of the next word. */
    @Test fun aPickInAFieldThatIsNearlyFullLeavesTheCursorWhereTheTextEnded() {
        open("Hi. world", 3)
        controller.onUpdateSelection(3, 3)
        editor.maxLength = 11
        assertNotNull(ui.bar[1])
        controller.onSuggestion(1)
        assertEquals(11, editor.text.length)
        assertEquals("the cursor is before the space, not inside world", " world", editor.text.substring(editor.cursor))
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

    /** The same, with the space coming before the pause check has run: the field is asked at the space itself. */
    @Test fun lettersTheAppAddsAfterTheCursorAreSeenByASpaceTypedRightAway() {
        open("so te", 5)
        type("h")
        assertEquals("the", ui.bar[1])
        editor.text.append("ran") // no report, and the 400 ms check has not run
        now += 100
        type(" ")
        assertEquals("so teh ran", editor.text.toString())
        type(",")
        assertEquals("so teh ,ran", editor.text.toString())
    }
}
