package com.markfoundry.keyboard.ui

import android.content.res.Configuration
import android.graphics.Color

/** Flat colour sets for the light and dark keyboard. The dark ones are neutral greys (no blue tint) sampled from a reference. */
class Theme(
    val background: Int,
    val letterKey: Int,
    val specialKey: Int,
    /** Shift while it is on: a white key with a dark arrow in both themes. */
    val shiftOnKey: Int,
    val shiftOnGlyph: Int,
    val keyShadow: Int,
    val text: Int,
    val subtleText: Int,
    val divider: Int,
    val pressedBar: Int,
    val barHighlight: Int,
    val accent: Int,
    val accentPressed: Int,
    val altHighlight: Int,
) {
    companion object {
        val LIGHT = Theme(
            background = Color.parseColor("#D0D3DA"),
            letterKey = Color.parseColor("#FFFFFF"),
            specialKey = Color.parseColor("#A9B0BA"),
            shiftOnKey = Color.parseColor("#FFFFFF"),
            shiftOnGlyph = Color.parseColor("#000000"),
            keyShadow = Color.parseColor("#8A8B90"),
            text = Color.parseColor("#000000"),
            subtleText = Color.parseColor("#60636B"),
            divider = Color.parseColor("#B9BCC2"),
            pressedBar = Color.parseColor("#C1C4CA"),
            barHighlight = Color.parseColor("#B3FFFFFF"),
            accent = Color.parseColor("#007AFF"),
            accentPressed = Color.parseColor("#0062CC"),
            altHighlight = Color.parseColor("#007AFF"),
        )
        val DARK = Theme(
            background = Color.parseColor("#2F2F2F"),
            letterKey = Color.parseColor("#6E6E6E"),
            specialKey = Color.parseColor("#494949"),
            shiftOnKey = Color.parseColor("#D5D5D5"),
            shiftOnGlyph = Color.parseColor("#000000"),
            keyShadow = Color.parseColor("#161616"),
            text = Color.parseColor("#FFFFFF"),
            subtleText = Color.parseColor("#B0B0B0"),
            divider = Color.parseColor("#444444"),
            pressedBar = Color.parseColor("#3C3C3C"),
            barHighlight = Color.parseColor("#33FFFFFF"),
            accent = Color.parseColor("#0A84FF"),
            accentPressed = Color.parseColor("#0766CC"),
            altHighlight = Color.parseColor("#0A84FF"),
        )

        /** [mode]: 0 follows the phone, 1 is always light, 2 always dark. */
        fun forMode(c: Configuration, mode: Int): Theme = when (mode) {
            1 -> LIGHT
            2 -> DARK
            else -> forConfig(c)
        }

        fun forConfig(c: Configuration): Theme =
            if ((c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT
    }
}
