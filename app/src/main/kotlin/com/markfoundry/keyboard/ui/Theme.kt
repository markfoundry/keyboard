package com.markfoundry.keyboard.ui

import android.content.res.Configuration
import android.graphics.Color

/** Flat colour sets for the light and dark keyboard. Values are tuned by eye. */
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
            background = Color.parseColor("#D1D4D9"),
            letterKey = Color.parseColor("#FFFFFF"),
            specialKey = Color.parseColor("#ACB1BA"),
            shiftOnKey = Color.parseColor("#FFFFFF"),
            shiftOnGlyph = Color.parseColor("#000000"),
            keyShadow = Color.parseColor("#898A8D"),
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
            background = Color.parseColor("#2A2A2C"),
            letterKey = Color.parseColor("#6B6B6D"),
            specialKey = Color.parseColor("#48484A"),
            shiftOnKey = Color.parseColor("#D9D9D9"),
            shiftOnGlyph = Color.parseColor("#000000"),
            keyShadow = Color.parseColor("#161617"),
            text = Color.parseColor("#FFFFFF"),
            subtleText = Color.parseColor("#B0B0B5"),
            divider = Color.parseColor("#454548"),
            pressedBar = Color.parseColor("#3A3A3C"),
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
