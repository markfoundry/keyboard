package com.markfoundry.keyboard.engine

/**
 * The letter keys of one keyboard layout, top row first. A row may hold any number of keys and a key that is not a
 * letter (the apostrophe on AZERTY). Rows are centred on [units] key widths, which is where the view puts them, so
 * everything that needs to know which keys are neighbours (typing costs, glide) reads the positions from here.
 */
class LetterLayout(val name: String, val rows: List<String>) {
    /** Key columns across: ten, or as many as the widest row needs. */
    val units: Int = maxOf(10, rows.maxOf { it.length })

    /** Letter keys beyond a-z, in row order: they take the slots from 26 on. */
    private val extras: String = rows.joinToString("").filter { it.isLetter() && it !in 'a'..'z' }

    /** Slots a-z are 0..25 whatever the layout; a letter with a key of its own beyond those follows. */
    val slotCount: Int = 26 + extras.length

    /** How many letter keys the layout really has. */
    val letterCount: Int = rows.sumOf { row -> row.count { it.isLetter() } }

    private val own = IntArray(TABLE) { -1 }
    private val folded = IntArray(TABLE) { -1 }
    private val xs = FloatArray(slotCount) { OFF_BOARD * (it + 1) }
    private val ys = FloatArray(slotCount)

    init {
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) {
            if (!c.isLetter()) continue
            val slot = if (c in 'a'..'z') c - 'a' else 26 + extras.indexOf(c)
            own[c.code] = slot
            xs[slot] = centreX(r, i)
            ys[slot] = r.toFloat()
        }
        for (c in 0 until TABLE) folded[c] = if (own[c] >= 0) own[c] else own[Letters.fold(c.toChar()).code]
    }

    /** The centre of key [i] of row [row], in key widths from the left edge. */
    fun centreX(row: Int, i: Int): Float = (units - rows[row].length) / 2f + i + 0.5f

    /** The slot of the key that types [c], or -1 when the layout has no such key. */
    fun slot(c: Char): Int = if (c.code < TABLE) own[c.code] else -1

    fun slotOwn(code: Int): Int = if (code in 0 until TABLE) own[code] else -1

    /** As [slot], but a letter without a key counts as the key it is held on: "é" is the e key. */
    fun slotFolded(code: Int): Int = if (code in 0 until TABLE) folded[code] else -1

    /** Where slot [s] is, in key widths and rows. A slot without a key is far off the board. */
    fun x(s: Int): Float = xs[s]
    fun y(s: Int): Float = ys[s]

    companion object {
        /** Every letter the supported languages use is below this code point. */
        private const val TABLE = 0x250
        private const val OFF_BOARD = -100f

        val QWERTY = LetterLayout("QWERTY", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"))
        val QWERTZ = LetterLayout("QWERTZ", listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"))
        /** The apostrophe sits beside n: French elides all the time ("l'homme", "c'est"). */
        val AZERTY = LetterLayout("AZERTY", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"))
        val SPANISH = LetterLayout("QWERTY", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"))
        val TURKISH = LetterLayout("Turkish Q", listOf("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"))
        val SWEDISH = LetterLayout("Nordic", listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm"))
        val DANISH = LetterLayout("Nordic", listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm"))
        val NORWEGIAN = LetterLayout("Nordic", listOf("qwertyuiopå", "asdfghjkløæ", "zxcvbnm"))
    }
}

/** Letters without their accents, for telling "the same letter, another accent" from a different letter. */
object Letters {
    private val GROUPS = listOf(
        "àáâãäåāăąæ" to 'a', "çćč" to 'c', "ďð" to 'd', "èéêëēėęě" to 'e', "ğ" to 'g', "ìíîïīįı" to 'i', "ł" to 'l',
        "ñńň" to 'n', "òóôõöøōœ" to 'o', "ř" to 'r', "śšşșß" to 's', "ťț" to 't', "ùúûüūů" to 'u', "ýÿ" to 'y',
        "źżž" to 'z',
    )
    private val table = HashMap<Char, Char>().also { m -> for ((from, to) in GROUPS) for (c in from) m[c] = to }

    /** The plain letter under [c]'s accent ("é" gives "e", "ı" gives "i"), or [c] itself. */
    fun fold(c: Char): Char = if (c.code < 0x80) c else table[c] ?: c
}
