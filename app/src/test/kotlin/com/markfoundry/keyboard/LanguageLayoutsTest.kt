package com.markfoundry.keyboard

import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.ui.FieldKind
import com.markfoundry.keyboard.ui.Key
import com.markfoundry.keyboard.ui.KeyA11y
import com.markfoundry.keyboard.ui.KeyKind
import com.markfoundry.keyboard.ui.KeySet
import com.markfoundry.keyboard.ui.Layouts
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Page
import com.markfoundry.keyboard.ui.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The letter keys of each language: which keys, where, how wide, and what is held on them. */
class LanguageLayoutsTest {
    private fun lang(id: String) = Languages.byId(id)
    private fun rows(lang: LanguageSpec, keys: KeySet = KeySet.TEXT) = Layouts.build(Page.LETTERS, showEmoji = true, showGlobe = false, keys = keys, lang = lang)
    private fun letters(row: List<Key>) = row.filter { it.kind == KeyKind.CHAR }.joinToString("") { it.label }
    private fun letterRows(id: String) = rows(lang(id)).take(3).map(::letters)
    private fun key(id: String, label: String) = rows(lang(id)).flatten().first { it.label == label }

    /** A 360 dp phone at density 3, the narrowest the keyboard is laid out for in portrait. */
    private val width = 1080f
    private val metrics = Metrics.portrait(3f)
    private fun placed(lang: LanguageSpec) = rows(lang).also { Layouts.place(it, width, metrics) }

    @Test fun eachLanguageGetsTheLettersOfItsLayout() {
        val qwerty = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        for (id in listOf("en_US", "hi_Latn", "pt_BR", "it", "nl", "pl", "ro")) assertEquals(id, qwerty, letterRows(id))
        assertEquals(listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), letterRows("es"))
        for (id in listOf("de", "cs")) assertEquals(id, listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"), letterRows(id))
        assertEquals(listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), letterRows("fr"))
        assertEquals(listOf("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"), letterRows("tr"))
        for (id in listOf("sv", "fi")) assertEquals(id, listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm"), letterRows(id))
        assertEquals(listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm"), letterRows("da"))
        assertEquals(listOf("qwertyuiopå", "asdfghjkløæ", "zxcvbnm"), letterRows("nb"))
    }

    @Test fun everyLanguageHasAllOfAToZ() {
        for (l in Languages.all) {
            val all = rows(l).take(3).joinToString("", transform = ::letters)
            for (c in 'a'..'z') assertTrue("${l.id} has no $c", c in all)
        }
    }

    @Test fun theEnglishKeysAreExactlyWhereTheyWere() {
        val rows = placed(Languages.ENGLISH)
        assertEquals(listOf(0.5f, 1f, 1f, 1f), rows[1].take(4).map { it.weight })
        assertEquals(listOf(1.3f, 0.2f, 1f), rows[2].take(3).map { it.weight })
        assertEquals(listOf(1f, 0.2f, 1.3f), rows[2].takeLast(3).map { it.weight })
        // The positions the keyboard had when the three rows were written out by hand.
        val pitch = (width - 2 * metrics.margin + metrics.hGap) / 10f
        fun x(units: Float) = metrics.margin + units * pitch
        assertEquals(x(0f), rows[0][0].x, 0f)
        assertEquals(x(0.5f), rows[1].first { it.label == "a" }.x, 0.001f)
        assertEquals(x(1.5f), rows[2].first { it.label == "z" }.x, 0.001f)
        assertEquals(x(8.7f), rows[2].last().x, 0.001f)
        for (row in rows) for (k in row) if (k.kind == KeyKind.CHAR) assertEquals(pitch - metrics.hGap, k.w, 0.001f)
    }

    @Test fun everyRowFillsTheWidthInEveryLanguage() {
        for (l in Languages.all) for (page in listOf(Page.LETTERS, Page.NUMBERS, Page.SYMBOLS)) {
            val rows = Layouts.build(page, showEmoji = true, showGlobe = true, lang = l).also { Layouts.place(it, width, metrics) }
            for (row in rows) {
                assertEquals("${l.id} starts at the margin", metrics.margin, row.first().x, 0.01f)
                val last = row.last()
                assertEquals("${l.id} page $page ends at the margin", width - metrics.margin, last.x + last.w, 0.6f)
                for (i in 1 until row.size) assertTrue("${l.id} keys overlap", row[i].x >= row[i - 1].x + row[i - 1].w - 0.01f)
            }
        }
    }

    @Test fun lettersInOneLayoutAreAllTheSameWidth() {
        for (l in Languages.all) {
            val widths = placed(l).take(3).flatten().filter { it.kind == KeyKind.CHAR }.map { it.w }
            assertEquals(l.id, widths.min(), widths.max(), 0.05f)
        }
    }

    @Test fun widerRowsKeepKeysAFingerCanHit() {
        val d = 3f
        fun letterDp(id: String) = placed(lang(id)).flatten().first { it.label == "a" }.let { (it.w + metrics.hGap) / d }
        assertEquals(36f, letterDp("en_US"), 0.01f)
        // Eleven and twelve keys across a 360 dp phone: narrower, but no narrower than other keyboards make them.
        assertEquals(360f / 11f, letterDp("sv"), 0.01f)
        assertEquals(30f, letterDp("tr"), 0.01f)
        for (l in Languages.all) assertTrue(l.id, letterDp(l.id) >= 30f - 0.01f)
        // The letters are drawn smaller to stay inside those keys, never below a readable size.
        assertEquals(1f, Layouts.letterScale(10), 0f)
        assertEquals(10f / 11f, Layouts.letterScale(11), 0f)
        assertEquals(0.84f, Layouts.letterScale(12), 0f)
    }

    @Test fun shiftAndDeleteStayAboutTheirUsualSizeInEveryLayout() {
        val usual = placed(Languages.ENGLISH)[2].first().w
        for (l in Languages.all) {
            val row = placed(l)[2]
            assertEquals(KeyKind.SHIFT, row.first().kind)
            assertEquals(KeyKind.DELETE, row.last().kind)
            assertEquals("${l.id} shift and delete match", row.first().w, row.last().w, 0.01f)
            assertTrue("${l.id} shift is ${row.first().w} px", row.first().w >= usual * 0.8f && row.first().w <= usual * 1.05f)
            // A gap, however small, keeps a slipped thumb off shift and delete.
            assertTrue(l.id, row[1].kind == KeyKind.SPACER && row[1].weight >= 0.15f - 0.001f)
        }
    }

    @Test fun theBottomRowAndTheOtherPagesAreTheSameInEveryLanguage() {
        fun names(row: List<Key>) = row.map { if (it.kind == KeyKind.CHAR) it.label else it.kind.name }
        val english = Languages.ENGLISH
        for (l in Languages.all) {
            assertEquals(names(rows(english)[3]), names(rows(l)[3]))
            assertEquals(placed(english)[3].map { it.w }, placed(l)[3].map { it.w })
            for (page in listOf(Page.NUMBERS, Page.SYMBOLS, Page.EMOJI)) {
                assertEquals(Layouts.build(page, true, false).map(::names), Layouts.build(page, true, false, lang = l).map(::names))
            }
            for (pad in listOf(KeySet(FieldKind.NUMBER), KeySet(FieldKind.PHONE))) {
                assertEquals(Layouts.build(Page.LETTERS, true, false, pad).map(::names), Layouts.build(Page.LETTERS, true, false, pad, lang = l).map(::names))
            }
        }
    }

    @Test fun emailAndWebAddressesAreTypedOnPlainQwertyInAnyLanguage() {
        for (id in listOf("fr", "de", "tr", "sv", "es")) for (kind in listOf(FieldKind.EMAIL, FieldKind.URL)) {
            val r = rows(lang(id), KeySet(kind))
            assertEquals("$id $kind", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), r.take(3).map(::letters))
            assertEquals("no Turkish capital in an address", "I", r[0].first { it.label == "i" }.labelUpper)
            assertEquals(Languages.ENGLISH, Layouts.lettersFor(KeySet(kind), lang(id)))
        }
        assertEquals(lang("tr"), Layouts.lettersFor(KeySet.TEXT, lang("tr")))
    }

    @Test fun heldLettersStartWithTheLanguagesOwn() {
        fun held(id: String, key: String) = key(id, key).alts.joinToString("")
        assertTrue(held("es", "a").startsWith("á") && held("es", "u").startsWith("úü"))
        assertTrue(held("fr", "e").startsWith("éèêë") && held("fr", "c").startsWith("ç") && held("fr", "o").startsWith("ôœ"))
        assertTrue(held("de", "a").startsWith("ä") && held("de", "o").startsWith("ö") && held("de", "u").startsWith("ü") && held("de", "s").startsWith("ß"))
        assertTrue(held("pt_BR", "a").startsWith("ãáàâ") && held("pt_BR", "o").startsWith("õóô") && held("pt_BR", "c").startsWith("ç"))
        assertTrue(held("it", "e").startsWith("èé") && held("it", "o").startsWith("ò"))
        assertTrue(held("nl", "e").startsWith("ëé") && held("nl", "i").startsWith("ï"))
        assertEquals("ąćęłńóśź".toList(), "acelnosz".map { held("pl", it.toString())[0] })
        assertTrue(held("pl", "z").startsWith("źż"))
        assertTrue(held("ro", "a").startsWith("ăâ") && held("ro", "s").startsWith("ș") && held("ro", "t").startsWith("ț") && held("ro", "i").startsWith("î"))
        assertEquals("áčďéíňóřšťúýž".toList(), "acdeinorstuyz".map { held("cs", it.toString())[0] })
        assertTrue(held("cs", "e").startsWith("éě") && held("cs", "u").startsWith("úů"))
    }

    @Test fun sharedHeldLettersFollowWithoutRepeats() {
        val english = key("en_US", "e").alts
        val french = key("fr", "e").alts
        assertEquals("English keeps the shared strip as it was", "èéêëēėę".map { it.toString() }, english)
        assertEquals(english.toSet(), french.toSet())
        assertEquals(french.size, french.toSet().size)
        assertEquals("Spanish question and exclamation marks are on the numbers page", listOf("¿"), Layouts.build(Page.NUMBERS, true, false, lang = lang("es"))[2].first { it.label == "?" }.alts)
    }

    @Test fun aLetterWithItsOwnKeyIsNotAlsoHeldOnAnother() {
        assertFalse("ñ" in key("es", "n").alts)
        assertFalse("å" in key("sv", "a").alts || "ä" in key("sv", "a").alts || "ö" in key("sv", "o").alts)
        assertFalse("ü" in key("tr", "u").alts || "ç" in key("tr", "c").alts || "ş" in key("tr", "s").alts)
        assertTrue("where it has no key it stays", "ü" in key("de", "u").alts && "ñ" in key("en_US", "n").alts)
    }

    @Test fun turkishKeysShowTurkishCapitals() {
        assertEquals("İ", key("tr", "i").labelUpper)
        assertEquals("I", key("tr", "ı").labelUpper)
        assertEquals("Ğ", key("tr", "ğ").labelUpper)
        assertEquals("I", key("en_US", "i").labelUpper)
    }

    @Test fun aScreenReaderHearsTheLanguageWhenThereIsMoreThanOne() {
        assertEquals("space", KeyA11y.describe(KeyKind.SPACE, "space", Shift.OFF, "return"))
        assertEquals("space, Deutsch", KeyA11y.describe(KeyKind.SPACE, "space", Shift.OFF, "return", "Deutsch"))
        assertEquals("next keyboard", KeyA11y.describe(KeyKind.GLOBE, "", Shift.OFF, "return"))
        assertEquals("next language", KeyA11y.describe(KeyKind.GLOBE, "", Shift.OFF, "return", "Deutsch"))
        assertEquals("accented letters are read as letters", "capital Ñ", KeyA11y.describe(KeyKind.CHAR, "ñ", Shift.ONCE, "return"))
    }

    @Test fun everyLetterKeyHasAScreenReaderNodeOfItsOwn() {
        for (l in Languages.all) {
            val ids = rows(l).flatMapIndexed { r, row -> row.indices.map { KeyA11y.keyId(r, it) } }
            assertEquals(l.id, ids.size, ids.toSet().size)
            assertTrue(ids.all { KeyA11y.isKey(it) })
        }
    }
}
