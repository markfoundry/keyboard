package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.engine.ClipboardHistory.Companion.EXPIRY_MS
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryTest {
    private fun pinsFile() = File(System.getProperty("java.io.tmpdir"), "kb-clip-${System.nanoTime()}/clip_pins.txt").apply {
        parentFile?.mkdirs(); parentFile?.deleteOnExit(); File(parentFile, ClipboardHistory.SEEN_FILE_NAME).deleteOnExit(); deleteOnExit()
    }

    private val h = ClipboardHistory(null)
    private fun copy(n: Int, at: Long = 0L, h: ClipboardHistory = this.h) = h.add(n.toLong(), "sample clip $n", at)
    private fun texts(now: Long = 0L, h: ClipboardHistory = this.h) = h.items(now).map { it.text }
    private fun idOf(n: Int) = h.items(0L).first { it.text == "sample clip $n" }.id

    @Test fun newestFirstAndACopyOfTheSameTextMovesToTheTop() {
        copy(1); copy(2); copy(3)
        assertEquals(listOf("sample clip 3", "sample clip 2", "sample clip 1"), texts())
        h.add(10, "sample clip 1", 0L)
        assertEquals(listOf("sample clip 1", "sample clip 3", "sample clip 2"), texts())
    }

    @Test fun thirtyClipsAtMostAndTextThatIsBlankOrTooLongIsSkipped() {
        for (i in 1..35) copy(i)
        assertEquals(30, texts().size)
        assertEquals("sample clip 35", texts().first())
        assertEquals("sample clip 6", texts().last())
        assertFalse(h.add(100, "   ", 0L))
        assertFalse(h.add(101, "x".repeat(ClipboardHistory.MAX_CHARS + 1), 0L))
        assertTrue(h.add(102, "x".repeat(ClipboardHistory.MAX_CHARS), 0L))
    }

    @Test fun anUnpinnedClipExpiresAnHourAfterItsCopyOnTheClockItWasGiven() {
        copy(1, at = 1_000L)
        assertEquals(1, texts(now = 1_000L + EXPIRY_MS - 1).size)
        assertEquals(0, texts(now = 1_000L + EXPIRY_MS).size)
    }

    @Test fun seeingTheSameCopyAgainChangesNothing() {
        copy(1, at = 0L); copy(2, at = 10L)
        assertFalse(h.add(2, "sample clip 2", 30 * 60_000L)) // the clipboard still holds that copy
        assertEquals(listOf("sample clip 2", "sample clip 1"), texts(now = 100L))
        assertEquals(1, texts(now = EXPIRY_MS + 5L).size) // clip 2 did not get a new hour: it ends an hour after its first sighting
        assertEquals(0, texts(now = EXPIRY_MS + 10L).size)
    }

    @Test fun aClipRemovedClearedOrExpiredDoesNotComeBackFromTheUnchangedClipboardOnlyANewCopyBringsItBack() {
        copy(1)
        h.remove(idOf(1))
        assertFalse(copy(1)) // swiped away; the clipboard still holds the same copy
        assertEquals(0, texts().size)
        assertTrue(h.add(2, "sample clip 1", 0L)) // copied again: a new timestamp

        h.clearUnpinned()
        assertFalse(h.add(2, "sample clip 1", 0L)) // cleared from the page; the clear from Settings is the next test
        copy(3)
        assertEquals(0, texts(now = EXPIRY_MS).size)
        assertFalse(copy(3, at = EXPIRY_MS)) // expired
        assertTrue(h.add(4, "sample clip 3", EXPIRY_MS))
    }

    @Test fun aClipClearedFromSettingsDoesNotComeBackFromTheSameClipboardEvenAfterARestart() {
        val f = pinsFile()
        val a = ClipboardHistory(f)
        copy(1, h = a)
        a.clearAll()
        a.save()
        assertFalse(copy(1, h = a)) // the clipboard still holds that copy
        assertEquals(0, texts(h = a).size)
        val b = ClipboardHistory(f).also { it.load() }
        assertFalse(copy(1, h = b)) // after a restart too: the last copy seen is on disk
        assertEquals(0, texts(h = b).size)
        assertTrue(copy(2, h = b)) // only a new copy is recorded
    }

    @Test fun pinsStayPastTheCapAndTheHourSurviveARestartAndAreNeverEvicted() {
        val f = pinsFile()
        val a = ClipboardHistory(f)
        copy(1, h = a)
        assertEquals(ClipboardHistory.Pin.PINNED, a.pin(a.items(0L).single().id, 0L))
        for (i in 2..40) copy(i, h = a)
        a.save()
        assertEquals(31, texts(now = 0L, h = a).size) // 30 unpinned plus the pin, which is first
        assertEquals("sample clip 1", texts(now = 0L, h = a).first())
        assertEquals(listOf("sample clip 1"), texts(now = 10 * EXPIRY_MS, h = a))

        val b = ClipboardHistory(f).apply { load() }
        assertEquals(listOf("sample clip 1"), texts(h = b))
        assertTrue(b.items(0L).single().pinned)
    }

    @Test fun aTwentyFirstPinIsRefusedAndAPinIsKeptWhenRecopied() {
        for (i in 1..21) copy(i)
        for (i in 1..20) assertEquals(ClipboardHistory.Pin.PINNED, h.pin(idOf(i), 0L))
        assertEquals(ClipboardHistory.Pin.FULL, h.pin(idOf(21), 0L))
        assertEquals(20, h.pinCount())
        h.add(50, "sample clip 7", 0L) // the pin is copied again
        assertTrue(h.items(0L).first { it.text == "sample clip 7" }.pinned)
        assertEquals(20, h.pinCount())
        h.unpin(idOf(7), 0L)
        assertEquals(19, h.pinCount())
    }

    @Test fun anUnpinnedClipIsTheNewestForAnotherHourSoAFullListDoesNotPushItOut() {
        val a = ClipboardHistory(pinsFile().apply { writeText("#v1\nold pin\n") }).apply { load() }
        val now = 2 * EXPIRY_MS
        for (i in 1..30) copy(i, at = now, h = a)
        a.unpin(a.items(now).first { it.text == "old pin" }.id, now)
        assertEquals("old pin", texts(now, a).first())
        assertEquals(30, texts(now, a).size)
    }

    @Test fun clearingKeepsPinsAndClearAllRemovesThemAndTheirFileForGood() {
        val f = pinsFile()
        val a = ClipboardHistory(f)
        copy(1, h = a); copy(2, h = a)
        val id = a.items(0L).first { it.text == "sample clip 1" }.id
        a.pin(id, 0L)
        a.save()
        a.clearUnpinned()
        assertEquals(listOf("sample clip 1"), texts(h = a))
        assertTrue(f.exists())
        a.unpin(id, 0L); a.pin(id, 0L) // a pin change not yet written
        // Settings deletes the file itself, the service empties its memory; a later save must not write the old pins back.
        f.delete()
        a.clearAll()
        a.save()
        assertFalse(f.exists())
        assertEquals(0, ClipboardHistory(f).apply { load() }.items(0L).size)

        val g = pinsFile() // and when the keyboard itself clears, the file goes with the pins
        val b = ClipboardHistory(g)
        copy(1, h = b)
        b.pin(b.items(0L).single().id, 0L)
        b.save()
        assertTrue(g.exists())
        b.clearAll()
        assertFalse(g.exists())
    }

    @Test fun pinsWithNewlinesAndBackslashesComeBackAsTheyWere() {
        val f = pinsFile()
        val a = ClipboardHistory(f)
        val odd = "line one\nline two\\n\r\ntail\\"
        a.add(1, odd, 0L)
        a.add(2, "#v1 looks like the file's header", 0L)
        for (c in a.items(0L)) a.pin(c.id, 0L)
        a.save()
        assertEquals(setOf(odd, "#v1 looks like the file's header"), ClipboardHistory(f).apply { load() }.items(0L).map { it.text }.toSet())
        for (c in a.items(0L)) a.unpin(c.id, 0L)
        a.save()
        assertFalse(f.exists()) // no pins left: nothing stays on disk
    }

    @Test fun theGateRecordsOnlyWhatMaySit() {
        fun gate(on: Boolean = true, open: Boolean = true, remember: Boolean = true, sensitive: Boolean = false, len: Int = 5, locked: Boolean = false) =
            ClipboardHistory.shouldRecord(on, open, remember, sensitive, len, locked)
        assertTrue(gate())
        assertFalse(gate(on = false))
        assertFalse(gate(remember = false)) // password and no-learning fields
        assertTrue(gate(open = false, remember = false)) // no field open: the field's rules do not apply
        assertFalse(gate(sensitive = true))
        assertFalse(gate(locked = true))
        assertFalse(gate(len = 0))
        assertFalse(gate(len = ClipboardHistory.MAX_CHARS + 1))
        assertFalse(ClipboardHistory.canShow(historyOn = true, locked = true, password = false))
        assertFalse(ClipboardHistory.canShow(historyOn = true, locked = false, password = true))
        assertFalse(ClipboardHistory.canShow(historyOn = false, locked = false, password = false))
        assertTrue(ClipboardHistory.canShow(historyOn = true, locked = false, password = false))
    }

    @Test fun aCopysAgeComesFromItsTimestampAndAWallClockChangeCannotMoveIt() {
        val wall = 5_000_000L
        assertEquals(1_000L, ClipboardHistory.recordedAtMono(wall, wall, 1_000L)) // just now
        assertEquals(1_000L, ClipboardHistory.recordedAtMono(wall + 30_000, wall, 1_000L)) // a little ahead: clamped to now
        assertEquals(1_000_000L - 30 * 60_000L, ClipboardHistory.recordedAtMono(wall - 30 * 60_000L, wall, 1_000_000L))
        assertNull(ClipboardHistory.recordedAtMono(wall - EXPIRY_MS, wall, 1_000_000L)) // already an hour old
        assertNull(ClipboardHistory.recordedAtMono(wall + 120_000, wall, 1_000_000L)) // from far ahead: not believed
        // Recorded at mono 1000; the phone's clock then jumps a day. The history only ever sees the monotonic time.
        copy(1, at = ClipboardHistory.recordedAtMono(wall, wall, 1_000L)!!)
        assertEquals(1, texts(now = 1_000L + EXPIRY_MS - 1).size)
        assertEquals(0, texts(now = 1_000L + EXPIRY_MS).size)
    }
}
