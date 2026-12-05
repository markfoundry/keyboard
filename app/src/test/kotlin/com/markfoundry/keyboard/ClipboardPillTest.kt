package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.InputController
import com.markfoundry.keyboard.ime.TextReplacements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The copied text offered in the bar: when it shows, when it hides, and what tapping it does. */
class ClipboardPillTest {
    private val editor = FakeEditor()
    private val ui = FakeUi()
    private var now = 1_000L
    private val user = UserWords(null)
    private val suggester = Suggester(Assets.dict, Assets.whitelist, user, Assets.next)
    private val sync = SyncScheduler()
    private val controller = InputController(
        editor, ui, { suggester }, { GlideMatcher(Assets.dict, Assets.next) }, { null }, user, sync, { now }, TextReplacements(null),
    )
    private val on = FieldConfig(suggest = true, learn = true, autoCap = false, autocorrect = true, doubleSpace = true, action = 0, clipboard = true)

    private fun open(config: FieldConfig = on) {
        editor.text.setLength(0); editor.cursor = 0
        controller.startInput(config, 0, 0)
    }

    private fun type(s: String) {
        for (ch in s) {
            if (ch == ' ') controller.onSpace() else controller.onText(ch.toString())
            controller.onUpdateSelection(editor.cursor, editor.cursor)
        }
    }

    @Test fun aFreshCopyIsOfferedInTheBar() {
        open()
        controller.setClip("hello there", 60_000)
        assertEquals("hello there", ui.clipShown)
    }

    @Test fun onlyTheFirstLineShowsAndLongTextIsCut() {
        open()
        controller.setClip("first line\nsecond line", 60_000)
        assertEquals("first line", ui.clipShown)
        controller.setClip("x".repeat(200), 60_000)
        assertEquals(60, ui.clipShown?.length)
    }

    @Test fun itStepsAsideWhileAWordIsBeingTypedAndComesBackAfterwards() {
        open()
        controller.setClip("copied", 60_000)
        type("hel")
        assertNull(ui.clipShown)
        type("lo ")
        assertEquals("copied", ui.clipShown)
    }

    @Test fun theGuessesKeepTheirPlacesAndTheRightSlotIsLeftFreeForIt() {
        open()
        controller.setClip("copied", 60_000)
        type("a")
        controller.onDelete(false)
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        assertEquals("copied", ui.clipShown)
        assertNull(ui.bar[2])
        assertTrue(ui.bar[0] != null)
    }

    @Test fun holdingThePillPutsAwayThatCopyForGood() {
        open()
        controller.setClip("copied", 60_000)
        controller.dismissClip()
        assertNull(ui.clipShown)
        assertFalse(controller.onPaste())
        type("a ")
        assertNull(ui.clipShown)
    }

    @Test fun aCopiedPictureIsOfferedAndPastedThroughTheField() {
        open()
        editor.takesImages = true
        controller.setClip("Image", 60_000, image = true)
        assertEquals("Image", ui.clipShown)
        assertTrue(ui.clipIsImage)
        assertTrue(controller.onPaste())
        assertEquals(1, editor.imagesPasted)
        assertEquals("", editor.text.toString())
        assertNull(ui.clipShown)
    }

    @Test fun aFieldThatRefusesThePictureKeepsTheOfferAndTypesNothing() {
        open()
        editor.takesImages = false
        controller.setClip("Image", 60_000, image = true)
        assertFalse(controller.onPaste())
        assertEquals("", editor.text.toString())
        assertEquals("Image", ui.clipShown)
    }

    @Test fun tappingPastesItAndTakesTheOfferAway() {
        open()
        type("see ")
        controller.setClip("https://example.com/a", 60_000)
        assertTrue(controller.onPaste())
        assertEquals("see https://example.com/a", editor.text.toString())
        assertNull(ui.clipShown)
        assertFalse(controller.onPaste())
    }

    @Test fun anOldOfferGoesWhenItsTimeIsUp() {
        open()
        controller.setClip("copied", 60_000)
        now += 61_000
        type("a ")
        assertNull(ui.clipShown)
        assertFalse(controller.onPaste())
    }

    @Test fun clearingTheClipboardTakesTheOfferAway() {
        open()
        controller.setClip("copied", 60_000)
        controller.setClip(null, 0)
        assertNull(ui.clipShown)
    }

    @Test fun nothingIsOfferedWhereTheFieldSaysNo() {
        open(on.copy(clipboard = false))
        controller.setClip("secret", 60_000)
        assertNull(ui.clipShown)
        assertFalse(controller.onPaste())
    }

    @Test fun pastedTextIsNotCorrectedLater() {
        open()
        controller.setClip("teh", 60_000)
        controller.onPaste()
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        // The quiet-time check re-reads the field, and finds the pasted word at the cursor as if it were being typed.
        now += 1_000
        sync.runDelayed()
        type(" ")
        assertEquals("teh ", editor.text.toString())
    }

    @Test fun aClipPickedOnTheClipboardPageIsPastedAsItIsAndNotCorrected() {
        open()
        type("see ")
        assertTrue(controller.pasteClip("teh"))
        controller.onUpdateSelection(editor.cursor, editor.cursor)
        now += 1_000
        sync.runDelayed()
        type(" ")
        assertEquals("see teh ", editor.text.toString())
        assertFalse(controller.pasteClip(""))
    }

    @Test fun pastingTheCopyThePillOffersTakesThePillAwayAndAnotherClipLeavesIt() {
        open()
        controller.setClip("copied", 60_000)
        controller.pasteClip("other clip")
        assertEquals("copied", ui.clipShown)
        controller.pasteClip("copied")
        assertNull(ui.clipShown)
        assertFalse(controller.onPaste())
    }
}
