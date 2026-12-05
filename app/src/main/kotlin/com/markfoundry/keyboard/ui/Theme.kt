package com.markfoundry.keyboard.ui

import android.content.res.Configuration

/**
 * The keyboard's colours, flat. A look is a table of plain Int values (no Color.parseColor, which gives 0 in unit
 * tests) so every pair can be checked for contrast; the accent is picked on top of it. The dark looks are neutral greys
 * (no blue tint) sampled from a reference.
 */
data class Theme(
    /** A dark look: decides the navigation-bar icons and how solid the emoji search pill is. */
    val dark: Boolean,
    val background: Int,
    val letterKey: Int,
    val specialKey: Int,
    /** Shift while it is on: a light key with a dark arrow (the other way round in the light High contrast). */
    val shiftOnKey: Int,
    val shiftOnGlyph: Int,
    val keyShadow: Int,
    /** A line round every key, or 0 for none: High contrast only. */
    val outline: Int,
    val text: Int,
    val subtleText: Int,
    val divider: Int,
    val pressedBar: Int,
    val barHighlight: Int,
    // The four below are filled in from the accent chosen in settings.
    /** Fills the return key, the open alternates and a locked shift key. */
    val accent: Int = 0,
    val accentPressed: Int = 0,
    /** Text and arrows on [accent]. */
    val onAccent: Int = 0,
    /** The accent as a thin mark on the keys and the background: the caret, a pinned clip, Clear, the glide trail. */
    val accentInk: Int = 0,
) {
    /** The emoji search pill's fill strength: a dark look's is solid. */
    val searchPillAlpha: Int get() = if (dark) 255 else 150

    companion object {
        const val CLASSIC = 0
        const val MIDNIGHT = 1
        const val PAPER = 2
        const val HIGH_CONTRAST = 3
        val PRESET_NAMES = listOf("Classic", "Midnight", "Paper", "High contrast")
        val ACCENT_NAMES = listOf("Blue", "Green", "Orange", "Pink", "Purple", "Red")
        /** Classic's own choice, the setting every earlier version had: 0 follows the phone, 1 light, 2 dark. */
        val MODE_NAMES = listOf("Automatic", "Light", "Dark")

        /** A saved preset or accent from an older or damaged settings file is read as the nearest valid one. */
        fun presetOf(saved: Int) = saved.coerceIn(0, PRESET_NAMES.size - 1)
        fun accentOf(saved: Int) = saved.coerceIn(0, ACCENT_NAMES.size - 1)

        /**
         * The colours for the saved [preset], Classic's [mode] and [accent]. Classic follows [mode], Midnight is always dark,
         * Paper always light and High contrast follows the phone ([phoneDark]).
         */
        fun of(preset: Int, mode: Int, accent: Int, phoneDark: Boolean): Theme {
            val look = when (presetOf(preset)) {
                MIDNIGHT -> MIDNIGHT_LOOK
                PAPER -> PAPER_LOOK
                HIGH_CONTRAST -> if (phoneDark) HC_DARK else HC_LIGHT
                else -> if (mode == 2 || (mode != 1 && phoneDark)) CLASSIC_DARK else CLASSIC_LIGHT
            }
            val t = look.tones[accentOf(accent)]
            return look.base.copy(accent = t.fill, accentPressed = darker(t.fill), onAccent = t.on, accentInk = t.ink)
        }

        fun forConfig(c: Configuration, preset: Int, mode: Int, accent: Int): Theme =
            of(preset, mode, accent, (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)

        private fun rgb(v: Int) = v or -0x1000000
        /** The resting accent a little darker, for a key held down. */
        private fun darker(c: Int) = rgb((((c shr 16) and 0xFF) * 85 / 100 shl 16) or (((c shr 8) and 0xFF) * 85 / 100 shl 8) or ((c and 0xFF) * 85 / 100))

        /** An accent in one look: its fill, the colour of text on it, and the darker or lighter shade for thin marks. */
        private class Tone(val fill: Int, val on: Int, val ink: Int)
        private fun tone(fill: Int, on: Int, ink: Int) = Tone(rgb(fill), rgb(on), rgb(ink))
        private class Look(val base: Theme, val tones: List<Tone>)

        private const val WHITE = 0xFFFFFF
        private const val BLACK = 0x000000

        // Accents, in the order of ACCENT_NAMES. The fill carries 4.5:1 text; the ink stands off the keys and the background.
        private val LIGHT_TONES = listOf(
            tone(0x0071E3, WHITE, 0x0A57BD), tone(0x1A7F37, WHITE, 0x136329), tone(0xB84A00, WHITE, 0x9A3E00),
            tone(0xC4175B, WHITE, 0xB0124F), tone(0x7A3CCB, WHITE, 0x6733B3), tone(0xC62828, WHITE, 0xB01E1E),
        )
        private val DARK_TONES = listOf(
            tone(0x0A6EE6, WHITE, 0x9ECBFF), tone(0x1B8038, WHITE, 0x8EE0A3), tone(0xC25100, WHITE, 0xFFB878),
            tone(0xD81B60, WHITE, 0xFFB8D2), tone(0x8444E0, WHITE, 0xD9C4FF), tone(0xD32F2F, WHITE, 0xFFB8B0),
        )
        // High contrast: fill and ink are one colour, 7:1 against the text on it and the surfaces under it.
        private val HC_LIGHT_TONES = listOf(
            tone(0x0A42A9, WHITE, 0x0A42A9), tone(0x0A5623, WHITE, 0x0A5623), tone(0x822F00, WHITE, 0x822F00),
            tone(0x930940, WHITE, 0x930940), tone(0x5B2AA8, WHITE, 0x5B2AA8), tone(0x931212, WHITE, 0x931212),
        )
        private val HC_DARK_TONES = listOf(
            tone(0x86C0FF, BLACK, 0x86C0FF), tone(0x6EE79A, BLACK, 0x6EE79A), tone(0xFFB066, BLACK, 0xFFB066),
            tone(0xFF9FC2, BLACK, 0xFF9FC2), tone(0xD0B4FF, BLACK, 0xD0B4FF), tone(0xFFA49C, BLACK, 0xFFA49C),
        )

        private val CLASSIC_LIGHT = Look(
            Theme(
                dark = false, background = rgb(0xD0D3DA), letterKey = rgb(0xFFFFFF), specialKey = rgb(0xA9B0BA),
                shiftOnKey = rgb(0xFFFFFF), shiftOnGlyph = rgb(0x000000), keyShadow = rgb(0x8A8B90), outline = 0,
                text = rgb(0x000000), subtleText = rgb(0x484B52), divider = rgb(0xB9BCC2), pressedBar = rgb(0xC1C4CA),
                barHighlight = 0xB3FFFFFF.toInt(),
            ),
            LIGHT_TONES,
        )
        private val CLASSIC_DARK = Look(
            Theme(
                dark = true, background = rgb(0x2F2F2F), letterKey = rgb(0x6E6E6E), specialKey = rgb(0x494949),
                shiftOnKey = rgb(0xD5D5D5), shiftOnGlyph = rgb(0x000000), keyShadow = rgb(0x161616), outline = 0,
                text = rgb(0xFFFFFF), subtleText = rgb(0xC8C8C8), divider = rgb(0x444444), pressedBar = rgb(0x3C3C3C),
                barHighlight = 0x33FFFFFF,
            ),
            DARK_TONES,
        )
        private val MIDNIGHT_LOOK = Look(
            Theme(
                dark = true, background = rgb(0x000000), letterKey = rgb(0x2E2E2E), specialKey = rgb(0x1A1A1A),
                shiftOnKey = rgb(0xD5D5D5), shiftOnGlyph = rgb(0x000000), keyShadow = rgb(0x000000), outline = 0,
                text = rgb(0xFFFFFF), subtleText = rgb(0xA6A6A6), divider = rgb(0x2A2A2A), pressedBar = rgb(0x262626),
                barHighlight = 0x33FFFFFF,
            ),
            DARK_TONES,
        )
        private val PAPER_LOOK = Look(
            Theme(
                dark = false, background = rgb(0xE8E1D2), letterKey = rgb(0xFBF8F1), specialKey = rgb(0xCFC6B2),
                shiftOnKey = rgb(0xFBF8F1), shiftOnGlyph = rgb(0x1B1712), keyShadow = rgb(0xA39C8A), outline = 0,
                text = rgb(0x1B1712), subtleText = rgb(0x564E40), divider = rgb(0xCDC4B0), pressedBar = rgb(0xD9D1BF),
                barHighlight = 0xB3FFFFFF.toInt(),
            ),
            LIGHT_TONES,
        )
        private val HC_LIGHT = Look(
            Theme(
                dark = false, background = rgb(0xFFFFFF), letterKey = rgb(0xFFFFFF), specialKey = rgb(0xE6E6E6),
                shiftOnKey = rgb(0x000000), shiftOnGlyph = rgb(0xFFFFFF), keyShadow = rgb(0x000000), outline = rgb(0x000000),
                text = rgb(0x000000), subtleText = rgb(0x000000), divider = rgb(0x595959), pressedBar = rgb(0xC8C8C8),
                barHighlight = rgb(0xD0D0D0), // solid and clearly grey: white over the white backdrop would not show the pick
            ),
            HC_LIGHT_TONES,
        )
        private val HC_DARK = Look(
            Theme(
                dark = true, background = rgb(0x000000), letterKey = rgb(0x202020), specialKey = rgb(0x2E2E2E),
                shiftOnKey = rgb(0xFFFFFF), shiftOnGlyph = rgb(0x000000), keyShadow = rgb(0xFFFFFF), outline = rgb(0xFFFFFF),
                text = rgb(0xFFFFFF), subtleText = rgb(0xFFFFFF), divider = rgb(0xA6A6A6), pressedBar = rgb(0x404040),
                barHighlight = 0x33FFFFFF,
            ),
            HC_DARK_TONES,
        )
    }
}
