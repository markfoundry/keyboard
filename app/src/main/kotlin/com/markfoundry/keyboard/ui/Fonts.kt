package com.markfoundry.keyboard.ui

import android.content.Context
import android.graphics.Typeface

/** The keyboard's typeface: Inter (SIL Open Font License, see NOTICE), one variable file read at two weights: regular for keys, light for the suggestion bar. */
class Fonts private constructor(val regular: Typeface, val light: Typeface) {
    companion object {
        @Volatile private var cached: Fonts? = null

        fun get(context: Context): Fonts = cached ?: synchronized(this) {
            cached ?: Fonts(weight(context, 400), weight(context, 370)).also { cached = it }
        }

        /** A missing or unreadable font file leaves the phone's own typeface in place rather than failing. */
        private fun weight(context: Context, w: Int): Typeface = try {
            Typeface.Builder(context.applicationContext.assets, "fonts/Inter.ttf").setFontVariationSettings("'wght' $w").build()
        } catch (e: Exception) {
            null
        } ?: Typeface.DEFAULT
    }
}
