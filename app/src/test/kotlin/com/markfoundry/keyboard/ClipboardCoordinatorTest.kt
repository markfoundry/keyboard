package com.markfoundry.keyboard

import android.text.InputType.TYPE_CLASS_TEXT
import android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
import android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.ime.ClipSnap
import com.markfoundry.keyboard.ime.ClipboardCoordinator
import com.markfoundry.keyboard.ime.FieldConfig
import com.markfoundry.keyboard.ime.FieldRules
import com.markfoundry.keyboard.ime.TypingPrefs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is recorded, and what the clipboard page may show and do, against the real field rules. */
class ClipboardCoordinatorTest {
    private val history = ClipboardHistory(null)
    private var snap: ClipSnap? = null
    private var on = true
    private var locked = false
    private var field: FieldConfig? = FieldRules.config(TYPE_CLASS_TEXT, 0, TypingPrefs())
    private var wall = 1_000_000L
    private var mono = 50_000L
    private val pasted = ArrayList<String>()
    private var saves = 0
    private var reads = 0
    private val clips = ClipboardCoordinator(history, { snap }, { on }, { locked }, { field }, { text, _ -> pasted += text; true }, { saves++ }, { wall }, { mono })

    private fun copy(n: Int, sensitive: Boolean = false, to: ClipboardCoordinator = clips): Boolean {
        wall += 1_000
        snap = ClipSnap(wall, sensitive) { reads++; "sample clip $n" }
        return to.record()
    }

    private fun texts() = clips.items().map { it.text }

    @Test fun theBarSwitchDoesNotDecideAndEveryCopyWhileNoFieldIsOpenIsKept() {
        // "Clipboard in the Bar" off: the field's own rules still say remember, and the history records.
        val barOff = FieldRules.config(TYPE_CLASS_TEXT, 0, TypingPrefs(clipboard = false))
        assertFalse(barOff.clipboard)
        field = barOff
        assertTrue(copy(1))
        field = null // the keyboard is hidden: the listener still hears every copy, not only the last
        assertTrue(copy(2)); assertTrue(copy(3))
        field = barOff
        assertEquals(listOf("sample clip 3", "sample clip 2", "sample clip 1"), texts())
        assertEquals(3, saves)
    }

    @Test fun aPasswordOrIncognitoFieldRecordsNothingAndThatCopyIsNotPickedUpLater() {
        for (cfg in listOf(
            FieldRules.config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0, TypingPrefs()),
            FieldRules.config(TYPE_CLASS_TEXT, IME_FLAG_NO_PERSONALIZED_LEARNING, TypingPrefs()),
        )) {
            field = cfg
            assertFalse(copy(1))
            field = FieldRules.config(TYPE_CLASS_TEXT, 0, TypingPrefs())
            assertFalse(clips.record()) // the next field opens: the same copy is not looked at again
            assertEquals(emptyList<String>(), texts())
        }
    }

    @Test fun aSensitiveCopyTheSwitchAndTheLockEachStopTheRecording() {
        assertFalse(copy(1, sensitive = true))
        on = false
        assertFalse(copy(2))
        assertEquals(0, reads) // neither a sensitive copy nor one made with the history off is even read
        on = true; locked = true
        assertFalse(copy(3))
        locked = false
        assertEquals(emptyList<String>(), texts())
        assertTrue(copy(4))
    }

    @Test fun anOldOrFutureCopyIsNotBelievedAndAnUnreadableClipboardIsTriedAgain() {
        snap = ClipSnap(wall - ClipboardHistory.EXPIRY_MS - 1, false) { "sample clip 1" }
        assertFalse(clips.record())
        snap = null
        assertFalse(clips.record())
        assertTrue(copy(2))
    }

    @Test fun theHistoryIsHiddenAndInertWhileLockedOrInAPasswordFieldOrWithTheSwitchOff() {
        copy(1)
        assertTrue(clips.available())
        val id = clips.items().single().id
        for (hide in listOf<() -> Unit>({ locked = true }, { on = false }, { field = FieldRules.config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0, TypingPrefs()) }, { field = null })) {
            hide()
            assertFalse(clips.available())
            assertEquals(emptyList<String>(), texts())
            assertFalse(clips.pick(id))
            assertFalse(clips.togglePin(id))
            clips.remove(id); clips.clear()
            locked = false; on = true; field = FieldRules.config(TYPE_CLASS_TEXT, 0, TypingPrefs())
            assertEquals(listOf("sample clip 1"), texts()) // nothing was changed behind the closed page
        }
        assertTrue(pasted.isEmpty())
    }

    @Test fun turningTheHistoryOffClearsWhatIsNotPinnedAtOnce() {
        copy(1); copy(2)
        clips.togglePin(clips.items().first { it.text == "sample clip 1" }.id)
        clips.historyOff()
        assertEquals(1, history.items(mono).size)
        assertEquals("sample clip 1", history.items(mono).single().text) // the pin stays saved, but nothing shows
        on = false
        assertEquals(emptyList<String>(), texts())
    }

    @Test fun aClipIsPastedWithItsCopyKeyAndThePinLimitIsReported() {
        for (i in 1..21) copy(i)
        val all = clips.items()
        for (c in all.take(20)) assertTrue(clips.togglePin(c.id))
        assertFalse(clips.togglePin(all.last().id))
        assertTrue(clips.pick(all.first().id))
        assertEquals(listOf(all.first().text), pasted)
    }

    @Test fun aCopySwipedAwayOrSkippedStaysGoneAfterTheKeyboardRestarts() {
        val dir = File(System.getProperty("java.io.tmpdir"), "kb-clip-${System.nanoTime()}").apply { mkdirs() }
        val pins = File(dir, ClipboardHistory.FILE_NAME)
        fun start(h: ClipboardHistory) = ClipboardCoordinator(h, { snap }, { on }, { locked }, { field }, { _, _ -> true }, { h.save() }, { wall }, { mono })
        try {
            val first = start(ClipboardHistory(pins).apply { load() })
            assertTrue(copy(1, to = first))
            first.remove(first.items().single().id)
            val h = ClipboardHistory(pins) // restarted; the phone still holds that copy
            val second = start(h)
            assertFalse(second.record()) // nothing is decided before the saved key is read
            h.load()
            assertFalse(second.record())
            assertTrue(second.items().isEmpty())
            field = FieldRules.config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0, TypingPrefs())
            assertFalse(copy(2, to = second))
            field = FieldRules.config(TYPE_CLASS_TEXT, 0, TypingPrefs())
            val third = start(ClipboardHistory(pins).apply { load() })
            assertFalse(third.record()) // a password field's copy is not picked up after a restart either
            assertTrue(copy(3, to = third)) // only a new copy is
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun clearFromSettingsRemovesPinsToo() {
        copy(1)
        clips.togglePin(clips.items().single().id)
        clips.forget()
        assertEquals(emptyList<String>(), texts())
        assertEquals(0, history.pinCount())
        assertFalse(clips.record()) // the clipboard still holds the same copy: clearing must not bring it back
        assertEquals(emptyList<String>(), texts())
    }

    @Test fun thePasswordFlagComesFromTheFieldRules() {
        assertTrue(FieldRules.config(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0, TypingPrefs()).password)
        assertFalse(FieldRules.config(TYPE_CLASS_TEXT, IME_FLAG_NO_PERSONALIZED_LEARNING, TypingPrefs()).password) // incognito still shows its history
    }
}
