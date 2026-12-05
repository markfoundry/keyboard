package com.markfoundry.keyboard

import com.markfoundry.keyboard.ui.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun channel(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
    private fun luminance(c: Int) = 0.2126 * channel(c shr 16 and 255) + 0.7152 * channel(c shr 8 and 255) + 0.0722 * channel(c and 255)
    private fun ratio(a: Int, b: Int) = (maxOf(luminance(a), luminance(b)) + 0.05) / (minOf(luminance(a), luminance(b)) + 0.05)
    /** [fg] drawn at [alpha] over a solid [bg]. */
    private fun over(fg: Int, alpha: Int, bg: Int): Int = listOf(16, 8, 0).fold(0) { acc, s ->
        acc or (Math.round((fg shr s and 255) * alpha / 255.0 + (bg shr s and 255) * (1 - alpha / 255.0)).toInt() shl s)
    }

    /** Each look as it shows on a phone in the given mode; Midnight and Paper are tried on the phone mode that disagrees with them. */
    private class Case(val name: String, val preset: Int, val mode: Int, val phoneDark: Boolean) {
        val highContrast get() = preset == Theme.HIGH_CONTRAST
        fun theme(accent: Int) = Theme.of(preset, mode, accent, phoneDark)
    }
    private val cases = listOf(
        Case("classic light", Theme.CLASSIC, 1, true), Case("classic dark", Theme.CLASSIC, 2, false),
        Case("midnight", Theme.MIDNIGHT, 0, false), Case("paper", Theme.PAPER, 0, true),
        Case("high contrast light", Theme.HIGH_CONTRAST, 0, false), Case("high contrast dark", Theme.HIGH_CONTRAST, 0, true),
    )

    /**
     * WCAG 2.x, every look in every accent. Text is 4.5:1 and icons and marks 3:1. High contrast holds every pair below
     * to 7:1: text, subtle text, glyphs, tab icons, on-accent text (resting and pressed), accent marks and the key outline.
     * The return key's label is 16 dp regular, not large text, so on-accent text is held to 4.5:1 and no 3:1 exception is
     * taken. A tab icon is checked at the strength it is drawn with over its highlight, the search box at its own strength.
     * Accent marks sit on a key (the glide trail's solid line, a pin on a pressed card) but never on the pressed bar: a
     * pressed Clear or pin takes the text colour.
     */
    private fun failures(c: Case, accent: Int): List<String> {
        val t = c.theme(accent)
        val text = if (c.highContrast) 7.0 else 4.5
        val mark = if (c.highContrast) 7.0 else 3.0
        val pill = over(t.specialKey, t.searchPillAlpha, t.background)
        val searching = over(t.specialKey, 150, t.background)
        val bar = over(t.barHighlight, t.barHighlight ushr 24, t.background)
        val tab = over(t.accent, 70, t.background)
        return listOf(
            Triple("text on letter key", ratio(t.text, t.letterKey), text), Triple("text on special key", ratio(t.text, t.specialKey), text),
            Triple("text on background", ratio(t.text, t.background), text), Triple("text on pressed bar", ratio(t.text, t.pressedBar), text),
            Triple("text on word highlight", ratio(t.text, bar), text), Triple("text on search pill", ratio(t.text, pill), text),
            Triple("subtle text on background", ratio(t.subtleText, t.background), text), Triple("subtle text on pill", ratio(t.subtleText, pill), text),
            Triple("shift arrow on shift", ratio(t.shiftOnGlyph, t.shiftOnKey), mark), Triple("subtle glyph on letter key", ratio(t.subtleText, t.letterKey), mark),
            Triple("subtle glyph on pressed bar", ratio(t.subtleText, t.pressedBar), mark),
            Triple("word highlight on background", ratio(bar, t.background), 1.2), // the mark of the word space will commit
            Triple("close cross on subtle", ratio(t.specialKey, t.subtleText), mark),
            Triple("idle tab icon", ratio(over(t.subtleText, 0xB8, t.background), t.background), mark),
            Triple("open tab icon", ratio(over(t.text, 0xD0, tab), tab), mark),
            Triple("on-accent text on accent", ratio(t.onAccent, t.accent), text), Triple("on-accent text on pressed accent", ratio(t.onAccent, t.accentPressed), text),
            Triple("accent mark as text on background", ratio(t.accentInk, t.background), text),
            Triple("accent mark on letter key", ratio(t.accentInk, t.letterKey), mark), Triple("accent mark on special key", ratio(t.accentInk, t.specialKey), mark),
            Triple("accent mark on search pill", ratio(t.accentInk, pill), mark),
            Triple("accent mark in the search box", ratio(t.accentInk, searching), mark),
        ).plus(if (c.highContrast) listOf(Triple("key outline on background", ratio(t.outline, t.background), 7.0)) else emptyList())
            .filter { it.second < it.third }.map { "${c.name} accent $accent: ${it.first} ${"%.2f".format(it.second)} < ${it.third}" }
    }

    @Test fun everyLookAndAccentMeetsTheContrastBars() {
        val bad = cases.flatMap { c -> (0 until Theme.ACCENT_NAMES.size).flatMap { failures(c, it) } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun darkFlagFollowsTheLookNotTheIdentityOfAnObject() {
        for (phoneDark in listOf(false, true)) {
            assertTrue(Theme.of(Theme.MIDNIGHT, 0, 0, phoneDark).dark)
            assertFalse(Theme.of(Theme.PAPER, 0, 0, phoneDark).dark)
            assertEquals(phoneDark, Theme.of(Theme.HIGH_CONTRAST, 0, 0, phoneDark).dark)
            assertEquals(phoneDark, Theme.of(Theme.CLASSIC, 0, 0, phoneDark).dark) // Automatic follows the phone
            assertFalse(Theme.of(Theme.CLASSIC, 1, 0, phoneDark).dark)
            assertTrue(Theme.of(Theme.CLASSIC, 2, 0, phoneDark).dark)
        }
        assertEquals(0xFF000000.toInt(), Theme.of(Theme.MIDNIGHT, 0, 0, false).background) // true black for an OLED screen
    }

    @Test fun classicKeepsItsSurfacesAndTheOldSettingStillPicksThem() {
        val light = Theme.of(Theme.presetOf(0), 1, 0, true)
        assertEquals(listOf(0xFFD0D3DA, 0xFFFFFFFF, 0xFFA9B0BA, 0xFF8A8B90).map { it.toInt() }, listOf(light.background, light.letterKey, light.specialKey, light.keyShadow))
        val dark = Theme.of(Theme.presetOf(0), 2, 0, false)
        assertEquals(listOf(0xFF2F2F2F, 0xFF6E6E6E, 0xFF494949, 0xFF161616).map { it.toInt() }, listOf(dark.background, dark.letterKey, dark.specialKey, dark.keyShadow))
        assertEquals(Theme.of(Theme.CLASSIC, 0, 0, true), Theme.of(Theme.CLASSIC, 7, 0, true)) // a stray mode reads as Automatic
    }

    @Test fun savedValuesOutOfRangeAreReadAsTheNearestValidOne() {
        assertEquals(Theme.CLASSIC, Theme.presetOf(-3))
        assertEquals(Theme.HIGH_CONTRAST, Theme.presetOf(40))
        assertEquals(0, Theme.accentOf(-1))
        assertEquals(Theme.ACCENT_NAMES.size - 1, Theme.accentOf(99))
        assertEquals(Theme.of(Theme.HIGH_CONTRAST, 0, 5, true), Theme.of(99, 0, 99, true))
    }

    @Test fun accentsAreSixDistinctAndOnlyChangeTheAccentColours() {
        assertEquals(listOf("Blue", "Green", "Orange", "Pink", "Purple", "Red"), Theme.ACCENT_NAMES)
        for (c in cases) {
            val all = Theme.ACCENT_NAMES.indices.map { c.theme(it) }
            assertEquals(c.name, 6, all.map { it.accent }.toSet().size)
            assertEquals(c.name, 6, all.map { it.accentInk }.toSet().size)
            for (a in all) assertEquals(all[0], a.copy(accent = all[0].accent, accentPressed = all[0].accentPressed, onAccent = all[0].onAccent, accentInk = all[0].accentInk))
            assertTrue(all.all { it.accentPressed != it.accent })
        }
    }

    @Test fun eachLookAndAccentIsItsOwnColourSet() {
        val looks = cases.map { it.theme(0) }
        assertEquals(cases.size, looks.toSet().size)
        assertNotEquals(Theme.of(Theme.CLASSIC, 1, 0, false), Theme.of(Theme.PAPER, 0, 0, false))
        assertTrue(cases.filter { it.highContrast }.all { it.theme(0).outline != 0 })
        assertTrue(cases.filter { !it.highContrast }.all { it.theme(0).outline == 0 })
        // A pressed flat key and the idle emoji search pill are the special key on the backdrop, with no outline.
        assertTrue(looks.all { ratio(it.specialKey, it.background) >= 1.2 })
    }
}
