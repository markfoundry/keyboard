package com.markfoundry.keyboard.engine

import java.io.InputStream

/**
 * Read-only word list loaded once into a single byte array (see tools/build_dict.py for the layout).
 * Entries are sorted by key bytes, so prefix and exact lookups are binary searches with no allocation per probe.
 */
class Dictionary private constructor(private val data: ByteArray) {
    val size: Int = readInt(4)

    /** Identifies this exact build of the word list, so data keyed by word index can refuse a mismatched dictionary. */
    val crc: Int by lazy { java.util.zip.CRC32().also { it.update(data) }.value.toInt() }
    private val offsetsPos = 8
    private val blobPos = 8 + (size + 1) * 4

    private fun readInt(p: Int): Int =
        (data[p].toInt() and 0xFF) or ((data[p + 1].toInt() and 0xFF) shl 8) or
            ((data[p + 2].toInt() and 0xFF) shl 16) or ((data[p + 3].toInt() and 0xFF) shl 24)

    private fun entry(i: Int): Int = blobPos + readInt(offsetsPos + i * 4)

    /** Frequency 0..255, higher is more common. */
    fun freq(i: Int): Int = data[entry(i)].toInt() and 0xFF

    /** Valid word, but never offered as a suggestion. */
    fun isOffensive(i: Int): Boolean = (data[entry(i) + 1].toInt() and 1) != 0

    /** Key length in UTF-8 bytes (equals characters for the ASCII-only keys the keyboard can type). */
    fun keyLen(i: Int): Int = data[entry(i) + 2].toInt() and 0xFF

    fun key(i: Int): String {
        val p = entry(i)
        return String(data, p + 3, keyLen(i), Charsets.UTF_8)
    }

    /** The form to show: the key itself, or e.g. "American" / "I" / "OK" when the word is normally capitalised. */
    fun display(i: Int): String {
        val p = entry(i)
        if ((data[p + 1].toInt() and 2) == 0) return key(i)
        val dp = p + 3 + keyLen(i)
        return String(data, dp + 1, data[dp].toInt() and 0xFF, Charsets.UTF_8)
    }

    private fun compareKey(i: Int, q: ByteArray, qLen: Int): Int {
        val p = entry(i)
        val n = keyLen(i)
        val m = if (n < qLen) n else qLen
        for (k in 0 until m) {
            val d = (data[p + 3 + k].toInt() and 0xFF) - (q[k].toInt() and 0xFF)
            if (d != 0) return d
        }
        return n - qLen
    }

    /** One byte of the key, for scanning without building strings. */
    fun keyByte(i: Int, pos: Int): Int = data[entry(i) + 3 + pos].toInt() and 0xFF

    /** First index whose key is >= q. */
    fun lowerBound(q: ByteArray, qLen: Int = q.size): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareKey(mid, q, qLen) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun indexOf(word: String): Int {
        val q = word.toByteArray(Charsets.UTF_8)
        val i = lowerBound(q)
        return if (i < size && compareKey(i, q, q.size) == 0) i else -1
    }

    /** Indexes of every word starting with the lowercase ASCII letter [c]. */
    fun firstLetterRange(c: Char): IntRange {
        val lo = lowerBound(byteArrayOf(c.code.toByte()))
        val hi = lowerBound(byteArrayOf((c.code + 1).toByte()))
        return lo until hi
    }

    /** Indexes of every word that starts with a letter beyond ASCII ("école", "über"): they sort after "z". */
    fun nonAsciiRange(): IntRange = lowerBound(byteArrayOf(0x80.toByte())) until size

    /** True when the key at [i] starts with the first [len] of the given prefix bytes. */
    fun startsWith(i: Int, prefix: ByteArray, len: Int = prefix.size): Boolean {
        val n = keyLen(i)
        if (n < len) return false
        val p = entry(i) + 3
        for (k in 0 until len) if (data[p + k] != prefix[k]) return false
        return true
    }

    /**
     * The first word that starts with the first [len] bytes of [prefix], or -1 when none does. When those bytes are
     * a word themselves, that word is the answer (a word sorts before everything it begins).
     */
    fun firstWithPrefix(prefix: ByteArray, len: Int): Int {
        val i = lowerBound(prefix, len)
        return if (i < size && startsWith(i, prefix, len)) i else -1
    }

    companion object {
        fun load(stream: InputStream): Dictionary {
            val bytes = stream.use { it.readBytes() }
            require(bytes.size > 8 && bytes[0] == 'K'.code.toByte() && bytes[1] == 'B'.code.toByte() &&
                bytes[2] == 'D'.code.toByte() && bytes[3] == '1'.code.toByte()) { "Not a KBD1 dictionary" }
            return Dictionary(bytes)
        }
    }
}
