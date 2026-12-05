package com.markfoundry.keyboard.engine

import java.io.InputStream

/**
 * For each word, the few words most likely to follow it, and which words are names (see tools/build_next.py for the
 * KBN2 layout). Ids are indexes into the [Dictionary] the table was built against; [load] refuses a table built for
 * another one.
 */
class NextWords private constructor(
    private val data: ByteArray,
    private val count: Int,
    private val namesAt: Int,
    private val nameBytes: Int,
) {

    /** Up to three word ids that commonly follow [prevId], best first. Empty when the word is not in the table. */
    fun follow(prevId: Int): IntArray {
        if (prevId < 0) return EMPTY
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val id = u32(HEADER + mid * ENTRY)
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

    /**
     * True when word [id] is a name ("India", "Monday", "American"): typed all in lowercase, its capitalised display
     * form should replace it. Words that are just as common in lowercase ("march", "polish", "states") are not names.
     */
    fun isName(id: Int): Boolean {
        if (id < 0 || (id ushr 3) >= nameBytes) return false
        return (data[namesAt + (id ushr 3)].toInt() shr (id and 7)) and 1 != 0
    }

    private fun read(i: Int): IntArray {
        val p = HEADER + i * ENTRY
        val out = IntArray(3)
        var n = 0
        for (k in 1..3) {
            val id = u32(p + k * 4)
            if (id != NONE) out[n++] = id
        }
        return out.copyOf(n)
    }

    private fun u32(p: Int) = u32(data, p)

    companion object {
        /** The "start of a sentence" context. Above every word id, so it sorts last. */
        const val START = 0x7FFFFFFF
        private const val NONE = 0x7FFFFFFF
        private const val HEADER = 16
        private const val ENTRY = 16
        private val EMPTY = IntArray(0)

        private fun u32(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

        /**
         * Null when the file is not a KBN2 table, was built for a different dictionary or is damaged. With [dictSize]
         * (the dictionary's word count) a table naming a word outside the dictionary is refused too, so every id it
         * returns is safe to look up.
         */
        fun load(stream: InputStream, dictCrc: Int, dictSize: Int = Int.MAX_VALUE): NextWords? {
            val bytes = stream.use { it.readBytes() }
            if (bytes.size < HEADER || bytes[0] != 'K'.code.toByte() || bytes[1] != 'B'.code.toByte() ||
                bytes[2] != 'N'.code.toByte() || bytes[3] != '2'.code.toByte()
            ) return null
            if (u32(bytes, 4) != dictCrc) return null
            val count = u32(bytes, 8)
            val nameBytes = u32(bytes, 12)
            if (count < 0 || nameBytes < 0 || count > (bytes.size - HEADER) / ENTRY) return null
            val namesAt = HEADER + count * ENTRY
            if (nameBytes > bytes.size - namesAt) return null
            if (dictSize != Int.MAX_VALUE && nameBytes > (dictSize + 7) / 8) return null
            // Sorted, in range: the binary search and the callers' dictionary lookups rely on both.
            var last = -1
            for (i in 0 until count) {
                val p = HEADER + i * ENTRY
                val prev = u32(bytes, p)
                if (prev <= last || (prev != START && prev >= dictSize)) return null
                last = prev
                for (k in 1..3) {
                    val id = u32(bytes, p + k * 4)
                    if (id != NONE && (id < 0 || id >= dictSize)) return null
                }
            }
            return NextWords(bytes, count, namesAt, nameBytes)
        }
    }
}
