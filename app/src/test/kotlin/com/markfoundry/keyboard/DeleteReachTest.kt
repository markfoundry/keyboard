package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import org.junit.Assert.assertEquals
import org.junit.Test

/** Swiping the delete key left: words, then lines, are selected as the finger goes and deleted when it lifts. */
class DeleteReachTest {
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val controller = InputController(
        editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { null }, user, SyncScheduler(), { 1_000L }, TextReplacements(null),
    )
    private val config = FieldConfig(suggest = true, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0)

    private fun open(text: String, known: Boolean = true) {
        editor.text.setLength(0)
        editor.text.append(text)
        editor.cursor = text.length
        if (known) controller.startInput(config, text.length, text.length) else controller.startInput(config, -1, -1)
    }

    private fun selected() = editor.text.substring(editor.selStart, editor.cursor)

    @Test fun eachWordIsSelectedFirstAndDeletedOnRelease() {
        open("one two three ")
        controller.onDeleteReach(1, 0)
        assertEquals("three ", selected())
        assertEquals("one two three ", editor.text.toString())
        controller.onDeleteReach(2, 0)
        assertEquals("two three ", selected())
        controller.onDeleteReachEnd(true)
        assertEquals("one ", editor.text.toString())
        assertEquals(4, editor.cursor)
    }

    @Test fun slidingBackGivesWordsBack() {
        open("one two three")
        controller.onDeleteReach(3, 0)
        assertEquals("one two three", selected())
        controller.onDeleteReach(1, 0)
        assertEquals("three", selected())
        controller.onDeleteReachEnd(true)
        assertEquals("one two ", editor.text.toString())
    }

    @Test fun backAtTheStartDeletesNothing() {
        open("one two")
        controller.onDeleteReach(1, 0)
        controller.onDeleteReach(0, 0)
        controller.onDeleteReachEnd(true)
        assertEquals("one two", editor.text.toString())
        assertEquals(7, editor.cursor)
        assertEquals(7, editor.selStart)
    }

    @Test fun aCancelledTouchPutsTheCursorBack() {
        open("one two three")
        controller.onDeleteReach(2, 0)
        controller.onDeleteReachEnd(false)
        assertEquals("one two three", editor.text.toString())
        assertEquals(13, editor.cursor)
        assertEquals(13, editor.selStart)
    }

    @Test fun linesGoWholeAfterTheWords() {
        open("first\nsecond line abc")
        controller.onDeleteReach(0, 1)
        assertEquals("second line abc", selected())
        controller.onDeleteReach(0, 2)
        assertEquals("first\nsecond line abc", selected())
        controller.onDeleteReachEnd(true)
        assertEquals("", editor.text.toString())
    }

    @Test fun wordsThenALineStopAtTheLineStart() {
        open("first\nsecond line abc")
        controller.onDeleteReach(1, 1)
        assertEquals("second line abc", selected())
        controller.onDeleteReachEnd(true)
        assertEquals("first\n", editor.text.toString())
    }

    @Test fun anEmojiIsNeverCut() {
        open("hi 😀")
        controller.onDeleteReach(1, 0)
        assertEquals("😀", selected())
        controller.onDeleteReachEnd(true)
        assertEquals("hi ", editor.text.toString())
    }

    @Test fun whereTheCursorIsNotReportedTheWordsGoAtOnce() {
        open("one two three", known = false)
        controller.onDeleteReach(1, 0)
        assertEquals("one two ", editor.text.toString())
        controller.onDeleteReach(2, 0)
        assertEquals("one ", editor.text.toString())
        controller.onDeleteReachEnd(true)
        assertEquals("one ", editor.text.toString())
    }

    @Test fun theAppsReportsLeaveTheKeyboardInStep() {
        open("one two three")
        controller.onDeleteReach(1, 0)
        editor.deliver { s, e -> controller.onUpdateSelection(s, e) }
        controller.onDeleteReachEnd(true)
        editor.deliver { s, e -> controller.onUpdateSelection(s, e) }
        assertEquals("one two ", editor.text.toString())
        controller.onText("x")
        assertEquals("one two x", editor.text.toString())
    }
}
