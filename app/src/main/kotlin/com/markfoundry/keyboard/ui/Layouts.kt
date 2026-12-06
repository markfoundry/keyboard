package com.markfoundry.keyboard.ui

import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages

enum class KeyKind { CHAR, SHIFT, DELETE, SPACE, RETURN, GLOBE, EMOJI, TAB, MODE_NUM, MODE_ABC, MODE_SYM, SPACER }

object Page {
    const val LETTERS = 0
    const val NUMBERS = 1
    const val SYMBOLS = 2
    const val EMOJI = 3
    /** The clipboard history, opened from the emoji key's hold strip. Like the emoji page, only its bottom row is made of keys. */
    const val CLIPBOARD = 4
}

/** One-handed typing: the keys shrink towards one side of the screen. */
object Hand {
    const val NONE = 0
    const val LEFT = 1
    const val RIGHT = 2
}

/** What a text field is for, which decides the keys it gets. */
enum class FieldKind { TEXT, EMAIL, URL, NUMBER, PHONE }

/** The keys for one field. [decimal] and [signed] only matter on the number pad. */
data class KeySet(val kind: FieldKind, val decimal: Boolean = false, val signed: Boolean = false) {
    /** A 3x4 pad of large keys with no suggestion bar, only a return key where the bar would be. */
    val pad get() = kind == FieldKind.NUMBER || kind == FieldKind.PHONE

    companion object {
        val TEXT = KeySet(FieldKind.TEXT)
    }
}

object Shift {
    const val OFF = 0
    const val ONCE = 1
    const val LOCK = 2
}

/**
 * One key. [weight] is its width in key units; x/y/w/h are filled in by [Layouts.place]. [hint] is the small print
 * under a phone digit. A long press offers [alts] after the label, or only [alts] when [altsOnly] (hold 0 for +).
 * [upper] is the shifted label where the language's capital is not the usual one (the Turkish dotted I).
 */
class Key(
    val kind: KeyKind,
    val label: String,
    val weight: Float,
    val alts: List<String> = emptyList(),
    val hint: String = "",
    val altsOnly: Boolean = false,
    upper: String? = null,
) {
    val labelUpper: String = upper ?: label.uppercase()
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
        /** Below this screen height (in dp) the keyboard takes its low, compact form: phones on their side. */
        const val COMPACT_HEIGHT_DP = 480

        /** Whether a screen [screenHeightDp] tall gets the compact keys. Height decides, not orientation: an unfolded phone is wide but tall enough. */
        fun compact(screenHeightDp: Int): Boolean = screenHeightDp in 1 until COMPACT_HEIGHT_DP

        fun portrait(d: Float, scale: Float = 1f) = Metrics(50 * d, 9 * d, 42 * d * scale, 12 * d, 14 * d, 6 * d, 3 * d)
        fun landscape(d: Float, scale: Float = 1f) = Metrics(38 * d, 4 * d, 34 * d * scale, 8 * d, 8 * d, 5 * d, 4 * d)
    }

    /** The emoji grid's top (under the search pill) and bottom (above the tab row), for a screen of density [d]. */
    fun emojiTop(d: Float) = barH + 20 * d
    fun emojiBottom(d: Float) = barH + topPad + 3 * (keyH + vGap) - 4 * d

    /** The pads: tighter rows of taller keys in the same overall height. */
    fun pad(): Metrics = Metrics(barH, topPad, (keysHeight - 3 * hGap) / 4f, hGap, bottomPad, hGap, margin)
}

/**
 * The strip under the bottom row, which the keyboard shares with the system's navigation. Plain numbers in pixels so
 * the rules can be tested; the view feeds it the window insets.
 */
object Strip {
    /** How far below the keys a press still counts (with its effects held back until release). */
    const val SLOP_DP = 8f
    /**
     * A bar of system buttons under the keyboard is about 48 dp of tappable inset: three- or two-button navigation, and
     * also gesture navigation on Pixel-style phones, where the system draws a back (hide keyboard) button and a keyboard
     * switcher at the bottom of the keyboard's own window (the emulator reports nav 63 px, tappable 126 px). Samsung's
     * gesture navigation keeps its hide arrow in the bottom 30 dp or so (a 39 px handle, 84 px of gestures on the S24),
     * well under this. The strip is the system's inset and nothing more.
     */
    private const val BUTTON_BAR_MIN_DP = 40f

    enum class Zone { KEYS, SLOP, OUTSIDE }

    /** True when the system's buttons take the bottom [tappableBottom] pixels, so the globe needs a band above them. */
    fun buttonBar(tappableBottom: Int, density: Float): Boolean = tappableBottom >= BUTTON_BAR_MIN_DP * density

    /** What the system keeps at the bottom of the screen: the strip's height in px, and whether it is a bar of buttons. */
    data class Bottom(val strip: Int, val buttons: Boolean) {
        companion object { val NONE = Bottom(0, false) }
    }

    /** The bottom from the system's three bottom insets (px): the bar or its gesture zone, whichever is larger, or the full button bar. */
    fun bottom(nav: Int, gesture: Int, tappable: Int, density: Float): Bottom {
        val buttons = buttonBar(tappable, density)
        return Bottom(maxOf(nav, gesture, if (buttons) tappable else 0), buttons)
    }

    /**
     * Two readings of the same bar: what the keyboard's own window was handed, and what the system says for the display
     * ([display], only asked for when it is needed). The window's reading can arrive empty, and is not asked for again
     * until the keyboard is closed and opened once more, which left the bottom row under the home bar. So the display's
     * reading stands in for a window reading of 0, and for nothing else: whatever the window was handed is its own
     * truth, while the display's describes a full-screen app and can be larger (a tablet's taskbar, which is tucked
     * away while a keyboard is up), which would leave a blank band under the keys.
     *
     * The display's reading is only used from Android 15, where the keyboard window is drawn under the system bars and
     * its own reading is the one that can go missing (seen on a Galaxy S24 and on the API 35 emulator). Before that the
     * system may already lift the window above the bar, so the window's reading of 0 is right and adding the display's
     * would leave a second blank strip.
     */
    fun settle(window: Bottom, sdk: Int, display: () -> Bottom): Bottom =
        if (window.strip > 0 || sdk < DISPLAY_READING_FROM_SDK) window else display()
    private const val DISPLAY_READING_FROM_SDK = 35

    /** Where a touch at [y] falls against the bottom of the keys ([keysBottom], the keyboard's height without the strip). */
    fun zone(y: Float, keysBottom: Float, slop: Float): Zone = when {
        y < keysBottom -> Zone.KEYS
        y < keysBottom + slop -> Zone.SLOP
        else -> Zone.OUTSIDE
    }
}

object Layouts {
    /** The cell of the emoji key's strip that switches language; the other cells carry [Hand] values. */
    const val ITEM_GLOBE = 3
    /** The cell that opens the keyboard's settings. */
    const val ITEM_SETTINGS = 4
    /** The cell that opens the clipboard history. */
    const val ITEM_CLIPBOARD = 5

    /**
     * What the held emoji key offers, nearest the key first: the globe, then left, normal and right where one hand
     * applies, then the clipboard where the history may be shown, and last the settings, so letting go at once never
     * lands there.
     */
    fun emojiStripItems(globe: Boolean, oneHanded: Boolean, clipboard: Boolean = false): IntArray = buildList {
        if (globe) add(ITEM_GLOBE)
        if (oneHanded) { add(Hand.LEFT); add(Hand.NONE); add(Hand.RIGHT) }
        if (clipboard) add(ITEM_CLIPBOARD)
        add(ITEM_SETTINGS)
    }.toIntArray()

    /**
     * The item of the held emoji key's strip that letting go at once chooses, or -1 for none (the strip just closes).
     * The globe is the quick way to change language, so it is chosen only when there is a language to change to
     * ([manyLanguages]): with one language it would hand the phone to another keyboard. Without the globe it is the
     * one-handed side in use, which changes nothing.
     */
    fun emojiStripStart(items: IntArray, hand: Int, manyLanguages: Boolean): Int = when {
        items.isEmpty() -> -1
        items[0] == ITEM_GLOBE -> if (manyLanguages) 0 else -1
        else -> items.indexOf(hand)
    }

    /**
     * The item of a strip of [n] cells under a finger at [x], [y], or -1 once the finger has left the zone
     * ([zoneLeft]..[zoneBottom]: the strip and the key it grew from, with some slack): letting go there chooses nothing.
     * Item 0 is the cell nearest the key, which is the last cell when the strip grows to the left ([rtl]).
     */
    fun stripItemAt(
        x: Float, y: Float, left: Float, cell: Float, n: Int, rtl: Boolean,
        zoneLeft: Float, zoneTop: Float, zoneRight: Float, zoneBottom: Float,
    ): Int {
        if (n <= 0 || cell <= 0f || x < zoneLeft || x > zoneRight || y < zoneTop || y > zoneBottom) return -1
        val at = ((x - left) / cell).toInt().coerceIn(0, n - 1)
        return if (rtl) n - 1 - at else at
    }

    /**
     * What a finger at [x], [y] chooses on the held emoji key's strip. While it is still on the key the strip grew
     * from ([keyLeft]..[keyBottom], with [tolerance] around it) nothing has been chosen by hand, however much the
     * finger trembles, so the answer stays [rest], what letting go at once takes (see [emojiStripStart]): the first
     * cell sits right above the key, and going by x alone would pick it at the first twitch. Off the key it is the
     * cell under the finger, or -1 outside the zone (see [stripItemAt]).
     */
    fun stripChoice(
        x: Float, y: Float, rest: Int,
        keyLeft: Float, keyTop: Float, keyRight: Float, keyBottom: Float, tolerance: Float,
        left: Float, cell: Float, n: Int, rtl: Boolean,
        zoneLeft: Float, zoneTop: Float, zoneRight: Float, zoneBottom: Float,
    ): Int {
        val onKey = x >= keyLeft - tolerance && x <= keyRight + tolerance && y >= keyTop - tolerance && y <= keyBottom + tolerance
        return if (onKey) rest else stripItemAt(x, y, left, cell, n, rtl, zoneLeft, zoneTop, zoneRight, zoneBottom)
    }

    private val ALTS = mapOf(
        "a" to "àáâäæãåā", "e" to "èéêëēėę", "i" to "îïíīįì", "o" to "ôöòóœøōõ", "u" to "ûüùúū",
        "y" to "ÿý", "c" to "çćč", "n" to "ñń", "s" to "ßśš", "l" to "ł", "z" to "žźż", "d" to "ð",
        "$" to "€£¥₹¢", "-" to "–—•", "\"" to "“”„»«", "'" to "‘’", "?" to "¿", "!" to "¡", "0" to "°",
        "/" to "\\", "." to "…", "&" to "§", "%" to "‰",
    )

    /**
     * Held on the dot of a web address, nearest the finger first (the strip grows away from the key): .com, so holding
     * and letting go types it, then the endings of the phone's [region], then the usual ones. A Hindi ending shows on
     * phones set to India; it needs a font with Devanagari, which the system supplies.
     */
    fun dotEndings(region: String): List<String> {
        val cc = region.uppercase()
        val local = when (cc) {
            "IN" -> listOf(".in")
            "GB" -> listOf(".co.uk")
            "US", "" -> emptyList()
            else -> listOf("." + cc.lowercase())
        }
        val tail = when (cc) {
            "IN" -> listOf(".org", ".net", ".edu", ".\u092d\u093e\u0930\u0924")
            "US" -> listOf(".org", ".net", ".edu", ".us")
            else -> listOf(".org", ".net", ".edu")
        }
        return listOf(".com") + local + tail
    }

    /**
     * The emoji tabs: Frequently Used, then the eight groups in order. The view draws each as a line icon; the names
     * are what a screen reader says.
     */
    val EMOJI_TABS = listOf(
        "frequently used", "smileys and people", "animals and nature", "food and drink", "activity",
        "travel and places", "objects", "symbols", "flags",
    )

    private fun chars(s: String, weight: Float = 1f): List<Key> =
        s.map { c -> Key(KeyKind.CHAR, c.toString(), weight, ALTS[c.toString()]?.map { it.toString() } ?: emptyList()) }

    /**
     * What a held [key] offers in [lang]: the language's own letters first, nearest the finger, then the ones every
     * language shares. A letter that has a key of its own on the layout is not offered again.
     */
    fun alternates(key: String, lang: LanguageSpec): List<String> {
        val own = lang.alternates[key] ?: ""
        val shared = ALTS[key] ?: ""
        return (own + shared.filter { it !in own }).filter { lang.layout.slot(it) < 0 }.map { it.toString() }
    }

    /** One row of letter keys in [lang], with the capitals and the held letters of that language. */
    private fun letters(row: String, lang: LanguageSpec): List<Key> = row.map { c ->
        val label = c.toString()
        Key(KeyKind.CHAR, label, 1f, alternates(label, lang), upper = lang.upper(label))
    }

    /**
     * The three letter rows of [lang]'s layout, each centred on the layout's width. Shift and delete share what the bottom
     * letter row leaves, at most a little wider than a letter and a third so they stay the size they are on QWERTY.
     */
    private fun letterRows(lang: LanguageSpec): List<List<Key>> {
        val layout = lang.layout
        val units = layout.units.toFloat()
        fun centred(row: String): List<Key> {
            val side = (units - row.length) / 2f
            return if (side > 0f) listOf(spacer(side)) + letters(row, lang) + spacer(side) else letters(row, lang)
        }
        val bottom = layout.rows[2]
        val side = (units - bottom.length) / 2f
        val mod = minOf(MOD_WEIGHT * (units / 10f), side - MOD_MIN_GAP)
        val gap = Math.round((side - mod) * 100f) / 100f
        return listOf(
            centred(layout.rows[0]),
            centred(layout.rows[1]),
            listOf(Key(KeyKind.SHIFT, "", mod), spacer(gap)) + letters(bottom, lang) + spacer(gap) + Key(KeyKind.DELETE, "", mod),
        )
    }

    /** How much smaller the letters are drawn on a layout [units] keys wide, so they still sit inside their keys. */
    fun letterScale(units: Int): Float = if (units <= 10) 1f else maxOf(0.84f, 10f / units)

    private const val MOD_WEIGHT = 1.3f
    private const val MOD_MIN_GAP = 0.15f

    private fun spacer(weight: Float) = Key(KeyKind.SPACER, "", weight)

    /**
     * Mode key, optional emoji and globe keys, a space bar that takes whatever width is left, and return. Email
     * addresses trade some of the space bar for @ and a full stop; web addresses keep a full space bar beside one dot key
     * (the address bar is also a search box, so a space has to be typeable); the dot offers .com and the other endings
     * when held, and the slash is on the numbers page.
     */
    private fun bottomRow(mode: KeyKind, modeLabel: String, showEmoji: Boolean, showGlobe: Boolean, kind: FieldKind, region: String): List<Key> {
        val row = ArrayList<Key>(6)
        var used = 2.5f
        val modeWeight = if (showEmoji || showGlobe) 1.25f else 1.5f
        row += Key(mode, modeLabel, modeWeight); used += modeWeight
        if (showEmoji) { row += Key(KeyKind.EMOJI, "", 1.25f); used += 1.25f }
        if (showGlobe) { row += Key(KeyKind.GLOBE, "", 1.25f); used += 1.25f }
        val left = 10f - used
        when (kind) {
            FieldKind.EMAIL -> {
                row += Key(KeyKind.SPACE, "space", left - 2f)
                row += chars("@.")
            }
            FieldKind.URL -> {
                row += Key(KeyKind.SPACE, "space", left - 1.25f)
                row += Key(KeyKind.CHAR, ".", 1.25f, dotEndings(region), altsOnly = true)
            }
            else -> row += Key(KeyKind.SPACE, "space", left)
        }
        row += Key(KeyKind.RETURN, "return", 2.5f)
        return row
    }

    private const val PAD = 10f / 3f

    private fun padKeys(s: String, weight: Float = PAD) = s.map { Key(KeyKind.CHAR, it.toString(), weight) }

    /** 1-9, then the decimal point and/or minus sign the field allows (or a gap), 0 and delete. */
    private fun numberPad(keys: KeySet): List<List<Key>> {
        val corner = when {
            keys.decimal && keys.signed -> padKeys("-.", PAD / 2f)
            keys.decimal -> padKeys(".")
            keys.signed -> padKeys("-")
            else -> listOf(spacer(PAD))
        }
        return listOf(padKeys("123"), padKeys("456"), padKeys("789"), corner + padKeys("0") + Key(KeyKind.DELETE, "", PAD))
    }

    private val PHONE_LETTERS = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")

    /** A dial pad: letters under the digits, * and # in the corner, hold 0 for +. */
    private fun phonePad(): List<List<Key>> {
        val digits = (1..9).map { Key(KeyKind.CHAR, it.toString(), PAD, hint = PHONE_LETTERS[it - 1]) }
        return digits.chunked(3) + listOf(
            padKeys("*#", PAD / 2f) + Key(KeyKind.CHAR, "0", PAD, listOf("+"), hint = "+", altsOnly = true) + Key(KeyKind.DELETE, "", PAD),
        )
    }

    /**
     * The letters a field gets in [lang]: an email or web address is typed on plain QWERTY whatever the language,
     * since neither holds the language's own letters and both need every one of a-z.
     */
    fun lettersFor(keys: KeySet, lang: LanguageSpec): LanguageSpec =
        if (keys.kind == FieldKind.EMAIL || keys.kind == FieldKind.URL) Languages.ENGLISH else lang

    fun build(
        page: Int, showEmoji: Boolean, showGlobe: Boolean, keys: KeySet = KeySet.TEXT, region: String = "",
        lang: LanguageSpec = Languages.ENGLISH,
    ): List<List<Key>> = when {
        keys.kind == FieldKind.NUMBER -> numberPad(keys)
        keys.kind == FieldKind.PHONE -> phonePad()
        else -> buildPage(page, showEmoji, showGlobe, keys, region, lettersFor(keys, lang))
    }

    private fun buildPage(
        page: Int, showEmoji: Boolean, showGlobe: Boolean, keys: KeySet, region: String, lang: LanguageSpec,
    ): List<List<Key>> = when (page) {
        Page.NUMBERS -> listOf(
            chars("1234567890"),
            chars("-/:;()$&@\""),
            listOf(Key(KeyKind.MODE_SYM, "#+=", 1.5f)) + chars(".,?!'", 1.4f) + Key(KeyKind.DELETE, "", 1.5f),
            bottomRow(KeyKind.MODE_ABC, "ABC", showEmoji, showGlobe, keys.kind, region),
        )
        Page.SYMBOLS -> listOf(
            chars("[]{}#%^*+="),
            chars("_\\|~<>€£¥•"),
            listOf(Key(KeyKind.MODE_NUM, "123", 1.5f)) + chars(".,?!'", 1.4f) + Key(KeyKind.DELETE, "", 1.5f),
            bottomRow(KeyKind.MODE_ABC, "ABC", showEmoji, showGlobe, keys.kind, region),
        )
        // The emoji grid is drawn by the view; only the bottom row (ABC, the tabs, delete) is made of keys.
        Page.EMOJI -> listOf(
            emptyList(), emptyList(), emptyList(),
            listOf(Key(KeyKind.MODE_ABC, "ABC", 1.25f)) +
                EMOJI_TABS.map { Key(KeyKind.TAB, it, (10f - 2.5f) / EMOJI_TABS.size) } +
                Key(KeyKind.DELETE, "", 1.25f),
        )
        // The clipboard rows are drawn by the view; only ABC and delete are keys, and the gap between them is no key.
        Page.CLIPBOARD -> listOf(
            emptyList(), emptyList(), emptyList(),
            listOf(Key(KeyKind.MODE_ABC, "ABC", 1.25f), spacer(7.5f), Key(KeyKind.DELETE, "", 1.25f)),
        )
        else -> letterRows(lang) + listOf(bottomRow(KeyKind.MODE_NUM, "123", showEmoji, showGlobe, keys.kind, region))
    }

    /**
     * Puts every key (and gap) at its place for a keyboard [width] pixels wide. A row's weights add up to the key
     * widths it is divided into: ten, or more where a language's letters need a wider row.
     */
    fun place(rows: List<List<Key>>, width: Float, m: Metrics) {
        rows.forEachIndexed { r, row ->
            val units = row.sumOf { it.weight.toDouble() }.toFloat()
            val pitch = (width - 2 * m.margin + m.hGap) / (if (units > 0f) units else 10f)
            var x = m.margin
            val y = m.barH + m.topPad + r * (m.keyH + m.vGap)
            for (k in row) {
                val wp = k.weight * pitch
                k.x = x; k.y = y; k.w = wp - m.hGap; k.h = m.keyH
                x += wp
            }
        }
    }

    /**
     * The key nearest to (x, y) in the row band [y] falls in, for [rows] placed with [m]. Gaps and screen edges belong
     * to the closest key: on the letters the half-key gaps belong to the next key, while a pad's empty corner is no key.
     */
    fun hitKey(rows: List<List<Key>>, m: Metrics, x: Float, y: Float, pad: Boolean): Key? {
        if (rows.isEmpty()) return null
        val band = Math.floor(((y - m.barH - m.topPad + m.vGap / 2f) / (m.keyH + m.vGap)).toDouble()).toInt()
        var row = rows[band.coerceIn(0, rows.size - 1)]
        if (row.isEmpty()) row = rows.lastOrNull { it.isNotEmpty() } ?: return null
        var best: Key? = null
        var bestD = Float.MAX_VALUE
        for (k in row) {
            if (k.kind == KeyKind.SPACER) { if (pad && x >= k.x && x < k.x + k.w + m.hGap) return null; continue }
            val d = if (x < k.x) k.x - x else if (x > k.x + k.w) x - (k.x + k.w) else 0f
            if (d < bestD) { bestD = d; best = k }
        }
        return best
    }

    /**
     * The keyboard's width in a view [viewW] pixels wide. Phones use all of it, upright or on their side; anything
     * taller than a phone on its side (tablets, unfolded phones) caps it at [MAX_WIDTH_DP] so the keys stay typing size.
     */
    fun keyboardWidth(viewW: Float, density: Float, compact: Boolean): Float =
        if (compact) viewW else minOf(viewW, MAX_WIDTH_DP * density)

    const val MAX_WIDTH_DP = 640f

    /** A text size that fits [textW] (measured at [base]) into [maxW]: [base], or smaller in proportion. */
    fun fitTextSize(base: Float, textW: Float, maxW: Float): Float =
        if (textW <= maxW || textW <= 0f || maxW <= 0f) base else base * maxW / textW

    /** The cell width of a pop-up strip of [n] cells: [wanted], or less when the strip would not fit in [avail]. */
    fun stripCell(wanted: Float, n: Int, avail: Float): Float =
        if (n <= 0 || n * wanted <= avail || avail <= 0f) wanted else avail / n

    /** The left edge of a strip [stripW] wide that would start at [raw], kept [inset] inside a keyboard [width] wide. */
    fun stripLeft(raw: Float, stripW: Float, width: Float, inset: Float): Float {
        val max = width - inset - stripW
        return if (max < inset) inset else raw.coerceIn(inset, max)
    }

    /**
     * The top of a pop-up [h] tall that wants to sit [gap] above a key at [keyY]. Over the top row of a short keyboard
     * (landscape, or tall keys) there is no room, so it comes down to [minTop] and overlaps the key instead of being cut off.
     */
    fun popupTop(keyY: Float, h: Float, gap: Float, minTop: Float): Float = maxOf(minTop, keyY - h - gap)

    /** Where the letter keys of [g]'s layout are, for glide typing. Needs a placed letters page of that layout. */
    fun fillGlideGeometry(rows: List<List<Key>>, g: GlideGeometry) {
        var found = 0
        for (row in rows) for (k in row) {
            if (k.kind != KeyKind.CHAR || k.label.length != 1) continue
            val l = g.layout.slot(k.label[0])
            if (l < 0) continue
            g.cx[l] = k.x + k.w / 2f
            g.cy[l] = k.y + k.h / 2f
            g.keyW = k.w
            g.keyH = k.h
            found++
        }
        g.valid = found == g.layout.letterCount
    }
}
