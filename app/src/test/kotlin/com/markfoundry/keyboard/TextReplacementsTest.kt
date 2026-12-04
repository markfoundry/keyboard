package com.markfoundry.keyboard

import com.markfoundry.keyboard.ime.TextReplacements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TextReplacementsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun shortcutsMatchWhateverTheirCase() {
        val r = TextReplacements(null)
        assertNull(r.add("omw", "On my way!"))
        assertEquals("On my way!", r.lookup("omw"))
        assertEquals("On my way!", r.lookup("OMW"))
        assertNull(r.lookup("om"))
    }

    @Test fun shortcutsAreLettersOnlyAndBothPartsAreNeeded() {
        val r = TextReplacements(null)
        assertNotNull(r.add("e1", "x"))
        assertNotNull(r.add("my addr", "x"))
        assertNotNull(r.add("'s", "x"))
        assertNotNull(r.add("omw", "  "))
        assertNotNull(r.add("", "x"))
        assertNull(r.add("ill", "I will"))
        assertEquals("I will", r.lookup("ill"))
    }

    @Test fun phrasesStayOnOneLine() {
        val r = TextReplacements(null)
        r.add("addr", "1 Main St\n\tSpringfield")
        assertEquals("1 Main St Springfield", r.lookup("addr"))
    }

    @Test fun atMostAHundredButAnExistingShortcutCanChange() {
        val r = TextReplacements(null)
        val letters = "abcdefghijklmnopqrstuvwxyz"
        for (i in 0 until TextReplacements.MAX_ENTRIES) assertNull(r.add("x" + letters[i / 26] + letters[i % 26], "p$i"))
        assertNotNull(r.add("onemore", "p"))
        assertNull(r.add("xaa", "changed"))
        assertEquals("changed", r.lookup("xaa"))
        assertEquals(TextReplacements.MAX_ENTRIES, r.all.size)
        r.remove("XAA")
        assertNull(r.lookup("xaa"))
        assertNull(r.add("onemore", "p"))
    }

    @Test fun savedAndLoadedFromAPrivateFile() {
        val f = File(tmp.root, TextReplacements.FILE_NAME)
        val a = TextReplacements(f)
        a.add("omw", "On my way!")
        a.add("brb", "be right back")
        a.save()
        val b = TextReplacements(f)
        b.load()
        assertEquals(listOf("omw" to "On my way!", "brb" to "be right back"), b.all.map { it.shortcut to it.phrase })
    }

    @Test fun loadingSkipsBrokenLinesAndStopsAtTheLimit() {
        val f = File(tmp.root, TextReplacements.FILE_NAME)
        f.writeText("no tab here\n\tno shortcut\nok\tfine\n" + (0 until 150).joinToString("") { "w${"abcdefghij"[it / 15]}${"abcdefghijklmno"[it % 15]}\tp\n" })
        val r = TextReplacements(f)
        r.load()
        assertEquals("fine", r.lookup("ok"))
        assertEquals(TextReplacements.MAX_ENTRIES, r.all.size)
    }

    @Test fun aFileThatCannotBeWrittenIsNotACrash() {
        val nowhere = java.io.File(System.getProperty("java.io.tmpdir"), "kb-missing-${System.nanoTime()}/r.tsv")
        TextReplacements(nowhere).apply { add("omw", "On my way!"); save(); load() }
    }
}
