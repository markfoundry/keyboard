package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The space-bar cursor. Where the position is known the cursor is placed directly; arrow key events, which can leave
 * the field at its first and last character, are sent only when it is not.
 */
class CursorMoveTest {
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

    private fun open(text: String, at: Int = text.length) {
        editor.text.setLength(0); editor.text.append(text); editor.cursor = at
        editor.dropUpdates()
        controller.startInput(field, at, at)
    }

    private fun echo() = editor.deliver(controller::onUpdateSelection)

    @Test fun movesWithoutArrowKeys() {
        open("hello world", 5)
        controller.onCursorMove(-2)
        assertEquals(3, editor.cursor)
        controller.onCursorMove(4)
        assertEquals(7, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun atTheStartOfTheFieldNothingIsSent() {
        open("hello", 0)
        val bars = ui.history.size
        controller.onCursorMove(-1)
        assertEquals(0, editor.cursor)
        assertEquals(0, editor.arrowKeys)
        assertTrue("the field is not touched at all", editor.updates.isEmpty())
        assertEquals("and nothing is looked up again", bars, ui.history.size)
    }

    @Test fun atTheEndOfTheFieldNothingIsSent() {
        open("hello")
        controller.onCursorMove(1)
        assertEquals(5, editor.cursor)
        assertEquals(0, editor.arrowKeys)
        assertTrue(editor.updates.isEmpty())
    }

    @Test fun anEmptyFieldStaysPut() {
        open("")
        controller.onCursorMove(-1)
        controller.onCursorMove(1)
        assertEquals(0, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun aMovePastEitherEndStopsAtIt() {
        open("hello", 2)
        controller.onCursorMove(-5)
        assertEquals(0, editor.cursor)
        controller.onCursorMove(9)
        assertEquals(5, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun stepsFollowOneAnotherInAnAppThatReportsLateOrNever() {
        open("hello world")
        repeat(3) { controller.onCursorMove(-1) } // no report in between
        assertEquals(8, editor.cursor)
        editor.dropUpdates()
        repeat(2) { controller.onCursorMove(1) }
        assertEquals(10, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun oneStepCrossesAWholeEmojiOrAccentedLetter() {
        open("a😀éb") // a, an emoji (two chars), e with a combining accent (two chars), b
        controller.onCursorMove(-1)
        assertEquals(5, editor.cursor)
        controller.onCursorMove(-1)
        assertEquals(3, editor.cursor)
        controller.onCursorMove(-1)
        assertEquals(1, editor.cursor)
        controller.onCursorMove(2)
        assertEquals(5, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun theWordUnderTheNewCursorIsTheOneInTheBarAndTheOneCorrected() {
        open("so teh world")
        controller.onCursorMove(-6)
        echo()
        assertEquals(6, editor.cursor)
        assertEquals("the", ui.bar[1])
        now += 500
        controller.onSpace()
        assertEquals("so the  world", editor.text.toString())
    }

    @Test fun ourOwnMoveIsNotTakenForTheUserMovingTheCursor() {
        open("so teh world")
        controller.onCursorMove(-6)
        val bars = ui.history.size
        echo()
        assertEquals("the app's report of our move changes nothing", bars, ui.history.size)
    }

    @Test fun anUnknownPositionFallsBackToArrowKeys() {
        editor.text.append("hello"); editor.cursor = 5
        controller.startInput(field, -1, -1)
        controller.onCursorMove(-2)
        assertEquals(2, editor.arrowKeys)
        assertEquals(3, editor.cursor)
    }

    @Test fun aSelectionFallsBackToArrowKeys() {
        open("hello world")
        editor.select(0, 5)
        controller.onUpdateSelection(0, 5)
        controller.onCursorMove(1)
        assertEquals(1, editor.arrowKeys)
    }

    @Test fun aFieldThatCannotBeReadFallsBackToArrowKeys() {
        open("hello")
        echo()
        controller.onUpdateSelection(5, 5)
        editor.ready = false
        controller.onCursorMove(-1)
        controller.onCursorMove(1)
        assertEquals(2, editor.arrowKeys)
    }

    /** Some phones answer a read they cannot serve with an empty text: that is not the end of the field. */
    @Test fun anEmptyAnswerFromAFieldThatIsNotReadyIsNotTakenForTheEnd() {
        open("hello world", 5)
        echo()
        controller.onUpdateSelection(5, 5)
        editor.ready = false
        editor.emptyWhenNotReady = true
        controller.onCursorMove(1)
        assertEquals(1, editor.arrowKeys)
    }

    /** The app never reports, the user taps elsewhere: what we believe is stale, and moving from it would jump back. */
    @Test fun aStalePositionInAnAppThatNeverReportsIsNotTrusted() {
        open("hello world")
        editor.cursor = 2 // a tap nobody told us about
        controller.onCursorMove(-1)
        assertEquals(1, editor.arrowKeys)
        assertEquals(1, editor.cursor)
    }

    @Test fun anAppThatReportsIsTrustedWithoutCountingTheText() {
        open("hello world")
        editor.userMovesCursor(2)
        echo()
        controller.onCursorMove(-1)
        assertEquals(1, editor.cursor)
        assertEquals(0, editor.arrowKeys)
    }

    @Test fun aLongTextIsCountedOnlyWhereTheAppDoesNotReport() {
        val long = "word ".repeat(1000)
        open(long)
        controller.onCursorMove(-1)
        assertEquals("too much to count: arrow keys", 1, editor.arrowKeys)
        echo()
        controller.onCursorMove(-1)
        assertEquals("the app reports, so its position is trusted", 1, editor.arrowKeys)
        assertEquals(long.length - 2, editor.cursor)
    }

    @Test fun aNewFieldHasToReportAgainBeforeItIsTrusted() {
        open("hello world")
        editor.userMovesCursor(2)
        echo()
        open("other field")
        editor.cursor = 2 // a tap nobody told us about
        controller.onCursorMove(-1)
        assertEquals(1, editor.arrowKeys)
    }

    @Test fun rightToLeftTextKeepsArrowKeys() {
        open("שלום")
        controller.onCursorMove(-1)
        assertEquals(1, editor.arrowKeys)
    }

    @Test fun upAndDownStayArrowKeys() {
        open("one\ntwo")
        controller.onCursorMoveLines(-1)
        assertEquals(-1, editor.lineMoves)
    }
}
