package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.Key
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutsTest {
    private val email = KeySet(FieldKind.EMAIL)
    private val url = KeySet(FieldKind.URL)

    private fun names(row: List<Key>) = row.map { if (it.kind == KeyKind.CHAR) it.label else it.kind.name }

    private fun assertRowsFill(rows: List<List<Key>>) {
        for (row in rows) if (row.isNotEmpty()) assertEquals(10f, row.sumOf { it.weight.toDouble() }.toFloat(), 0.001f)
    }

    @Test fun plainTextKeepsItsBottomRow() {
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false)
        assertEquals(listOf("MODE_NUM", "EMOJI", "SPACE", "RETURN"), names(rows[3]))
        assertEquals(rows.map(::names), Layouts.build(Page.LETTERS, true, false, KeySet.TEXT).map(::names))
    }

    @Test fun emailGetsAtAndFullStopBesideANarrowerSpaceBar() {
        for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS)) {
            val rows = Layouts.build(page, showEmoji = true, showGlobe = false, keys = email)
            assertEquals(listOf("EMOJI", "SPACE", "@", ".", "RETURN"), names(rows[3]).drop(1))
            assertRowsFill(rows)
        }
        val plainSpace = Layouts.build(Page.LETTERS, true, false)[3].first { it.kind == KeyKind.SPACE }.weight
        val emailSpace = Layouts.build(Page.LETTERS, true, false, email)[3].first { it.kind == KeyKind.SPACE }.weight
        assertTrue(emailSpace < plainSpace)
    }

    @Test fun urlTradesTheSpaceBarForSlashAndDotCom() {
        val rows = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, keys = url)
        assertEquals(listOf("MODE_NUM", "EMOJI", ".", "/", ".com", "RETURN"), names(rows[3]))
        assertRowsFill(rows)
        assertRowsFill(Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = true, keys = url))
    }

    @Test fun holdingDotComOffersOtherEndings() {
        val dotCom = Layouts.build(Page.LETTERS, true, false, url)[3].first { it.label == ".com" }
        assertEquals(listOf(".net", ".org", ".edu", ".co.uk"), dotCom.alts)
    }
}
