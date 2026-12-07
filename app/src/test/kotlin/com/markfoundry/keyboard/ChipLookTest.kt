package com.markfoundry.keyboard

import com.markfoundry.keyboard.Contrast.over
import com.markfoundry.keyboard.Contrast.ratio
import com.markfoundry.keyboard.ui.ChipLook
import com.markfoundry.keyboard.ui.Metrics
import com.markfoundry.keyboard.ui.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The autofill chip is the clipboard pill's sibling: the same fill, as tall, and as readable in every look. */
class ChipLookTest {
    private val density = 2.75f

    private fun looks(): List<Triple<String, Theme, ChipLook>> = buildList {
        for (preset in Theme.PRESET_NAMES.indices) for (phoneDark in listOf(false, true)) for (accent in Theme.ACCENT_NAMES.indices) {
            val t = Theme.of(preset, 0, accent, phoneDark)
            add(Triple("${Theme.PRESET_NAMES[preset]} dark=$phoneDark accent=$accent", t, ChipLook.of(t, density, 99)))
        }
    }

    @Test fun theFillIsTheClipboardPillsFillInEveryLook() {
        for ((name, t, look) in looks()) {
            assertEquals(name, 170, look.fill ushr 24)
            assertEquals(name, t.specialKey and 0xFFFFFF, look.fill and 0xFFFFFF)
        }
    }

    @Test fun theCodeAndItsCaptionAreReadableOnTheChipInEveryLook() {
        val bad = buildList {
            for ((name, t, look) in looks()) {
                val chip = over(look.fill and 0xFFFFFF, look.fill ushr 24, t.background)
                val need = if (t.text == t.subtleText) 7.0 else 4.5 // High contrast sets both in the one colour and holds them to 7:1
                if (ratio(look.title, chip) < need) add("$name: code ${ratio(look.title, chip)}")
                if (ratio(look.caption, chip) < need) add("$name: caption ${ratio(look.caption, chip)}")
            }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun aChipIsAsTallAsTheClipboardPill() {
        // The pill is drawn from 7 dp under the top of the bar to 7 dp over its bottom.
        val bar = Metrics.portrait(density).barH
        assertEquals(Math.round(bar - 2 * ChipLook.PILL_MARGIN_DP * density), ChipLook.heightFor(bar, density))
    }

    @Test fun oneChipGetsAComfortableWidthAndSeveralShareTheRoomEqually() {
        val region = 801 // the part of a number pad's bar left of the return key, on a 420 dpi phone
        val gap = ChipLook.gapPx(density)
        val one = ChipLook.widthFor(1, region, density)
        assertEquals(Math.round(200 * density), one)
        val two = ChipLook.widthFor(2, region, density)
        assertEquals((region - 3 * gap) / 2, two)
        assertTrue(2 * two + 3 * gap <= region)
        assertEquals(0, ChipLook.widthFor(0, region, density))
    }

    @Test fun chipsNeverOverflowTheBarWhateverItsWidth() {
        for (region in listOf(0, 40, 200, 480, 801, 1080, 2400)) for (n in 1..3) {
            val w = ChipLook.widthFor(n, region, density)
            assertTrue("region=$region n=$n w=$w", w >= 0 && n * w + (n + 1) * ChipLook.gapPx(density) <= maxOf(region, (n + 1) * ChipLook.gapPx(density)))
            assertTrue("a lone chip is never wider than the room", n != 1 || w <= maxOf(0, region - 2 * ChipLook.gapPx(density)))
        }
    }

    @Test fun aLowBarOnAPhoneOnItsSideGetsAChipThatStillFitsAndSmallerType() {
        val bar = Metrics.landscape(density).barH
        val h = ChipLook.heightFor(bar, density)
        assertEquals(Math.round(bar - 2 * 5 * density), h)
        val low = ChipLook.of(Theme.of(0, 1, 0, false), density, h)
        val tall = ChipLook.of(Theme.of(0, 1, 0, false), density, ChipLook.heightFor(Metrics.portrait(density).barH, density))
        assertTrue(low.titleSp < tall.titleSp && low.captionSp < tall.captionSp)
        // The code is one line, at about 1.2 line height, and has to sit inside the chip.
        assertTrue(low.titleSp * 1.2f * density <= h)
        assertTrue(tall.titleSp * 1.2f * density <= ChipLook.heightFor(Metrics.portrait(density).barH, density))
    }
}
