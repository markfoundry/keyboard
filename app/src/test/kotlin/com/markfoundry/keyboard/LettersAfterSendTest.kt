package com.markfoundry.keyboard

import android.view.inputmethod.EditorInfo
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A sent message gives the letters back: by the send key, or by an app that empties the field itself. */
class LettersAfterSendTest {
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val sync = SyncScheduler()
    private lateinit var controller: InputController
    private val chat = FieldConfig(suggest = true, learn = true, autoCap = true, autocorrect = true, doubleSpace = true, action = 0)
    private val send = chat.copy(action = EditorInfo.IME_ACTION_SEND)

    @Before fun setUp() {
        controller = InputController(
            editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { EmojiIndex(emptyList()) }, user, sync, { now },
            TextReplacements(null),
        )
    }

    private fun open(config: FieldConfig) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
    }

    private fun type(s: String) {
        for (ch in s) {
            now += 120
            controller.onText(ch.toString())
            editor.deliver(controller::onUpdateSelection)
        }
    }

    /** What an app does when its own send button empties the field. */
    private fun appEmptiesField() {
        editor.text.setLength(0)
        editor.cursor = 0
        editor.updates.clear()
        controller.onUpdateSelection(0, 0)
    }

    @Test fun theSendKeyGivesTheLettersBack() {
        open(send)
        type("5")
        controller.onReturn()
        assertEquals(EditorInfo.IME_ACTION_SEND, editor.lastAction)
        assertEquals(1, ui.lettersAgainCount)
    }

    @Test fun aNewLineKeepsThePage() {
        open(chat)
        type("5")
        controller.onReturn()
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun anAppEmptyingTheFieldGivesTheLettersBack() {
        open(chat)
        type("see you at 5")
        appEmptiesField()
        assertEquals(1, ui.lettersAgainCount)
    }

    @Test fun deletingTheLastCharacterKeepsThePage() {
        open(chat)
        type("5")
        controller.onDelete(false)
        editor.deliver(controller::onUpdateSelection)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun deletingTheLastCharacterKeepsThePageWhenTheAppMergesItsReports() {
        open(chat)
        type("5")
        controller.onDelete(false)
        editor.deliverLast(controller::onUpdateSelection)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun deletingAWholeSelectionKeepsThePage() {
        open(chat)
        type("12345")
        editor.select(0, 5)
        controller.onUpdateSelection(0, 5)
        controller.onDelete(false)
        editor.deliver(controller::onUpdateSelection)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun tappingTheStartOfTextKeepsThePage() {
        open(chat)
        type("5")
        editor.userMovesCursor(0)
        editor.deliver(controller::onUpdateSelection)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun anEmptyFieldStaysQuietWhenTheAppReportsTheStart() {
        open(chat)
        controller.onUpdateSelection(0, 0)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun anAppThatRestartsInputOnSendGivesTheLettersBack() {
        open(chat)
        type("see you at 5")
        editor.text.setLength(0)
        editor.cursor = 0
        editor.updates.clear()
        controller.startInput(chat, 0, 0, restarting = true)
        assertEquals(1, ui.lettersAgainCount)
    }

    @Test fun aRestartWithTheTextStillThereKeepsThePage() {
        open(chat)
        type("5")
        controller.startInput(chat, editor.cursor, editor.cursor, restarting = true)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun aPasswordFieldIsNeverReadForIt() {
        open(FieldConfig.PLAIN)
        type("5")
        val before = editor.reads
        appEmptiesField()
        assertEquals(before, editor.reads)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun holdingDeleteDownToNothingKeepsThePage() {
        for (merged in listOf(false, true)) {
            open(chat)
            type("12 34 5")
            repeat(5) { controller.onDelete(true) } // word mode, as after a long hold
            assertEquals("", editor.text.toString())
            if (merged) editor.deliverLast(controller::onUpdateSelection) else editor.deliver(controller::onUpdateSelection)
        }
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun aDeleteSwipeThatTakesEverythingKeepsThePage() {
        open(chat)
        type("12 34 5")
        controller.onDeleteReach(3, 0)
        editor.deliver(controller::onUpdateSelection) // the selection preview
        controller.onDeleteReachEnd(true)
        assertEquals("", editor.text.toString())
        editor.deliver(controller::onUpdateSelection)
        assertEquals(0, ui.lettersAgainCount)
    }

    @Test fun aNewFieldIsNeverASend() {
        open(chat)
        type("5")
        editor.text.setLength(0)
        editor.cursor = 0
        controller.startInput(chat, 0, 0, restarting = false)
        assertEquals(0, ui.lettersAgainCount)
    }
}
