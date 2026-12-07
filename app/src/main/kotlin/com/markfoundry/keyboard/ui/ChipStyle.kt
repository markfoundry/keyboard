package com.markfoundry.keyboard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Bundle
import com.markfoundry.keyboard.R

/**
 * How an autofill chip looks, in plain numbers (pixels, ARGB) worked out from the keyboard's theme so it can be tested.
 *
 * The chip is the clipboard pill's sibling: the same soft fill, fully round, and the text set as a medium-weight code over
 * a small grey caption. The words themselves come from the autofill service.
 */
data class ChipLook(
    val fill: Int,
    val title: Int,
    val caption: Int,
    val titleSp: Float,
    val captionSp: Float,
    val sidePx: Int,
) {
    companion object {
        /** The clipboard pill's own alpha (`KeyboardView.drawClipPill` uses this too), so the two pills read as one family. */
        const val FILL_ALPHA = 170

        /** How many chips show at once: more than two would not fit beside each other on a narrow phone. */
        const val MAX_CHIPS = 2

        /** The chip's height for a bar [barPx] tall: the clipboard pill's margin, a little less on the low bar of a phone on its side. */
        fun heightFor(barPx: Float, density: Float): Int {
            val margin = (if (barPx >= TALL_BAR_DP * density) PILL_MARGIN_DP else LOW_MARGIN_DP) * density
            return Math.round(barPx - 2 * margin)
        }

        /** The space between chips, and between them and the ends of the bar's room. */
        fun gapPx(density: Float) = Math.round(GAP_DP * density)

        /**
         * The width chips are made at, and laid out at, in a bar [regionPx] wide: one gets a comfortable fixed width (a
         * wrap-content chip view fills the whole row), several share the room equally. A pill centres its words and shortens them.
         */
        fun widthFor(count: Int, regionPx: Int, density: Float): Int {
            if (count <= 0) return 0
            val room = (regionPx - (count + 1) * gapPx(density)).coerceAtLeast(0)
            return if (count == 1) minOf(room, Math.round(SINGLE_DP * density)) else room / count
        }

        fun of(theme: Theme, density: Float, chipPx: Int): ChipLook {
            // The code and its caption share one line of the chip; a phone on its side has a low bar, and so smaller type.
            val roomy = chipPx >= ROOMY_DP * density
            return ChipLook(
                fill = (theme.specialKey and 0x00FFFFFF) or (FILL_ALPHA shl 24),
                title = theme.text,
                caption = theme.subtleText,
                titleSp = if (roomy) 16f else 14f,
                captionSp = if (roomy) 12f else 11f,
                sidePx = Math.round(SIDE_DP * density),
            )
        }

        /** The clipboard pill sits this far from the top and bottom of the bar. */
        const val PILL_MARGIN_DP = 7f
        private const val LOW_MARGIN_DP = 5f
        private const val TALL_BAR_DP = 44f
        private const val ROOMY_DP = 34f
        private const val GAP_DP = 8f
        private const val SIDE_DP = 14f
        /** Room for a code and the caption "From Messages" at the type sizes above. */
        private const val SINGLE_DP = 200f
    }
}

/**
 * Writes the "style" an inline suggestions request carries, which the autofill service's renderer applies to the chips it
 * draws for us. The format is the one of androidx.autofill (Apache-2.0): nested bundles under fixed keys. It is written here
 * so that the keyboard needs no library for it.
 */
object ChipStyle {
    private const val VERSIONS = "androidx.autofill.inline.ui.version:key"
    /** The version of the format, which a chip's content (a slice) names too. */
    internal const val V1 = "androidx.autofill.inline.ui.version:v1"

    fun styles(look: ChipLook, context: Context): Bundle {
        val v1 = Bundle().apply {
            putBoolean("style_v1", true)
            putBundle("chip_style", view("view_style").apply {
                putParcelable("background", Icon.createWithResource(context, R.drawable.autofill_chip).setTint(look.fill))
                putIntArray("padding", intArrayOf(look.sidePx, 0, look.sidePx, 0))
            })
            putBundle("title_style", text(look.title, look.titleSp, "sans-serif-medium"))
            putBundle("subtitle_style", text(look.caption, look.captionSp, "sans-serif"))
            for (key in listOf("start_icon_style", "end_icon_style", "single_icon_chip_icon_style")) putBundle(key, image(look.caption))
            // A chip that is only an icon (a "manage" shortcut) gets no pill of its own.
            putBundle("single_icon_chip_style", view("view_style").apply { putIntArray("padding", intArrayOf(0, 0, 0, 0)) })
        }
        return Bundle().apply {
            putBundle(V1, v1)
            putStringArrayList(VERSIONS, arrayListOf(V1))
        }
    }

    private fun view(key: String) = Bundle().apply { putBoolean(key, true) }

    private fun text(color: Int, sp: Float, family: String) = view("text_view_style").apply {
        putInt("text_color", color)
        putFloat("text_size", sp)
        putString("text_font_family", family)
        putInt("text_font_style", Typeface.NORMAL)
    }

    private fun image(tint: Int) = view("image_view_style").apply { putParcelable("image_tint_list", ColorStateList.valueOf(tint)) }
}
