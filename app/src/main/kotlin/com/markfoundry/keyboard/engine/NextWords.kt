package com.markfoundry.keyboard.engine

import java.io.InputStream

/**
 * For each word, the few words most likely to follow it (see tools/build_next.py for the layout).
 * Ids are indexes into the [Dictionary] the table was built against; [load] refuses a table built for another one.
 */
class NextWords private constructor(private val data: ByteArray, private val count: Int) {

    /** Up to three word ids that commonly follow [prevId], best first. Empty when the word is not in the table. */
    fun follow(prevId: Int): IntArray {
        if (prevId < 0) return EMPTY
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val id = u16(HEADER + mid * ENTRY)
            when {
                id < prevId -> lo = mid + 1
                id > prevId -> hi = mid - 1
                else -> return read(mid)
            }
        }
        return EMPTY
    }

    /** Words that commonly start a sentence. */
    fun startFollowers(): IntArray = follow(START)

    private fun read(i: Int): IntArray {
        val p = HEADER + i * ENTRY
        val out = IntArray(3)
        var n = 0
        for (k in 1..3) {
            val id = u16(p + k * 2)
            if (id != NONE) out[n++] = id
        }
        return out.copyOf(n)
    }

    private fun u16(p: Int) = (data[p].toInt() and 0xFF) or ((data[p + 1].toInt() and 0xFF) shl 8)

    companion object {
        const val START = 0xFFFF
        private const val NONE = 0xFFFF
        private const val HEADER = 12
        private const val ENTRY = 8
        private val EMPTY = IntArray(0)

        /** Null when the file is not a next-word table or was built for a different dictionary. */
        fun load(stream: InputStream, dictCrc: Int): NextWords? {
            val bytes = stream.use { it.readBytes() }
            if (bytes.size < HEADER || bytes[0] != 'K'.code.toByte() || bytes[1] != 'B'.code.toByte() ||
                bytes[2] != 'N'.code.toByte() || bytes[3] != '1'.code.toByte()
            ) return null
            fun u32(p: Int) = (bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8) or
                ((bytes[p + 2].toInt() and 0xFF) shl 16) or ((bytes[p + 3].toInt() and 0xFF) shl 24)
            if (u32(4) != dictCrc) return null
            val count = u32(8)
            if (count < 0 || bytes.size < HEADER + count * ENTRY) return null
            return NextWords(bytes, count)
        }
    }
}
