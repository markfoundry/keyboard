package com.markfoundry.keyboard.ui

import com.markfoundry.keyboard.engine.GlideGeometry

enum class KeyKind { CHAR, SHIFT, DELETE, SPACE, RETURN, GLOBE, EMOJI, TAB, MODE_NUM, MODE_ABC, MODE_SYM, SPACER }

object Page {
    const val LETTERS = 0
    const val NUMBERS = 1
    const val SYMBOLS = 2
    const val EMOJI = 3
}

object Shift {
    const val OFF = 0
    const val ONCE = 1
    const val LOCK = 2
}

/** One key. [weight] is its width in key units; x/y/w/h are filled in by [Layouts.place]. */
class Key(
    val kind: KeyKind,
    val label: String,
    val weight: Float,
    val alts: List<String> = emptyList(),
) {
    val labelUpper: String = label.uppercase()
    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f
    var pressed = false
}

/** Sizes in pixels. Plain numbers so the same layout can be computed in unit tests. */
class Metrics(
    val barH: Float, val topPad: Float, val keyH: Float, val vGap: Float,
    val bottomPad: Float, val hGap: Float, val margin: Float,
) {
    val keysHeight get() = 4 * keyH + 3 * vGap
    val totalHeight get() = barH + topPad + keysHeight + bottomPad

    companion object {
        fun portrait(d: Float) = Metrics(44 * d, 6 * d, 42 * d, 12 * d, 14 * d, 6 * d, 3 * d)
        fun landscape(d: Float) = Metrics(38 * d, 4 * d, 34 * d, 8 * d, 8 * d, 5 * d, 4 * d)
    }
}

object Layouts {
    private val ALTS = mapOf(
        "a" to "àáâäæãåā", "e" to "èéêëēėę", "i" to "îïíīįì", "o" to "ôöòóœøōõ", "u" to "ûüùúū",
        "y" to "ÿý", "c" to "çćč", "n" to "ñń", "s" to "ßśš", "l" to "ł", "z" to "žźż", "d" to "ð",
        "$" to "€£¥₹¢", "-" to "–—•", "\"" to "“”„»«", "'" to "‘’", "?" to "¿", "!" to "¡", "0" to "°",
        "/" to "\\", "." to "…", "&" to "§", "%" to "‰",
    )

    /** One icon per emoji tab: Frequently Used, then the eight groups in order. */
    val EMOJI_TAB_ICONS = listOf("🕘", "😀", "🐻", "🍔", "⚽", "🚗", "💡", "🔣", "🏁")

    private fun chars(s: String, weight: Float = 1f): List<Key> =
        s.map { c -> Key(KeyKind.CHAR, c.toString(), weight, ALTS[c.toString()]?.map { it.toString() } ?: emptyList()) }

    private fun spacer(weight: Float) = Key(KeyKind.SPACER, "", weight)

    /** mode key, optional emoji and globe keys, a space bar that takes whatever width is left, and return. */
    private fun bottomRow(mode: KeyKind, modeLabel: String, showEmoji: Boolean, showGlobe: Boolean): List<Key> {
        val row = ArrayList<Key>(5)
        var used = 2.5f
        val modeWeight = if (showEmoji || showGlobe) 1.25f else 1.5f
        row += Key(mode, modeLabel, modeWeight); used += modeWeight
        if (showEmoji) { row += Key(KeyKind.EMOJI, "", 1.25f); used += 1.25f }
        if (showGlobe) { row += Key(KeyKind.GLOBE, "", 1.25f); used += 1.25f }
        row += Key(KeyKind.SPACE, "space", 10f - used)
        row += Key(KeyKind.RETURN, "return", 2.5f)
        return row
    }

    fun build(page: Int, showEmoji: Boolean, showGlobe: Boolean): List<List<Key>> = when (page) {
        Page.NUMBERS -> listOf(
            chars("1234567890"),
            chars("-/:;()$&@\""),
            listOf(Key(KeyKind.MODE_SYM, "#+=", 1.5f)) + chars(".,?!'", 1.4f) + Key(KeyKind.DELETE, "", 1.5f),
            bottomRow(KeyKind.MODE_ABC, "ABC", showEmoji, showGlobe),
        )
        Page.SYMBOLS -> listOf(
            chars("[]{}#%^*+="),
            chars("_\\|~<>€£¥•"),
            listOf(Key(KeyKind.MODE_NUM, "123", 1.5f)) + chars(".,?!'", 1.4f) + Key(KeyKind.DELETE, "", 1.5f),
            bottomRow(KeyKind.MODE_ABC, "ABC", showEmoji, showGlobe),
        )
        // The emoji grid is drawn by the view; only the bottom row (ABC, the tabs, delete) is made of keys.
        Page.EMOJI -> listOf(
            emptyList(), emptyList(), emptyList(),
            listOf(Key(KeyKind.MODE_ABC, "ABC", 1.25f)) +
                EMOJI_TAB_ICONS.map { Key(KeyKind.TAB, it, (10f - 2.5f) / EMOJI_TAB_ICONS.size) } +
                Key(KeyKind.DELETE, "", 1.25f),
        )
        else -> listOf(
            chars("qwertyuiop"),
            listOf(spacer(0.5f)) + chars("asdfghjkl") + spacer(0.5f),
            listOf(Key(KeyKind.SHIFT, "", 1.5f)) + chars("zxcvbnm") + Key(KeyKind.DELETE, "", 1.5f),
            bottomRow(KeyKind.MODE_NUM, "123", showEmoji, showGlobe),
        )
    }

    /** Puts every key at its place for a keyboard [width] pixels wide. */
    fun place(rows: List<List<Key>>, width: Float, m: Metrics) {
        val pitch = (width - 2 * m.margin + m.hGap) / 10f
        rows.forEachIndexed { r, row ->
            var x = m.margin
            val y = m.barH + m.topPad + r * (m.keyH + m.vGap)
            for (k in row) {
                val wp = k.weight * pitch
                if (k.kind != KeyKind.SPACER) { k.x = x; k.y = y; k.w = wp - m.hGap; k.h = m.keyH }
                x += wp
            }
        }
    }

    /** Where the 26 letter keys are, for glide typing. Needs a placed letters page. */
    fun fillGlideGeometry(rows: List<List<Key>>, g: GlideGeometry) {
        var found = 0
        for (row in rows) for (k in row) {
            if (k.kind != KeyKind.CHAR || k.label.length != 1) continue
            val l = k.label[0] - 'a'
            if (l !in 0..25) continue
            g.cx[l] = k.x + k.w / 2f
            g.cy[l] = k.y + k.h / 2f
            g.keyW = k.w
            g.keyH = k.h
            found++
        }
        g.valid = found == 26
    }
}
