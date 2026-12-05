package com.markfoundry.keyboard.engine

import java.lang.ref.WeakReference

/**
 * Finds the dictionary words that may be one or two edits away from a typed word without trying every edit.
 *
 * This is the symmetric-delete idea of SymSpell (Wolf Garbe, MIT), written from its description: each word is filed
 * under every string left after deleting up to two of its letters, and a typed word is looked up under its own
 * deletes. Two strings within k edits always share a string reachable by at most k deletes from each. Like SymSpell's
 * prefix option, only the first [PREFIX] letters are used, which bounds the deletes per word; and words shorter than
 * [LONG_WORD] letters are filed only under single deletes, since two edits in a short word leave too little of it.
 *
 * No strings are stored: a delete is a 32-bit hash that picks a bucket of word ids. Hits are candidates only and
 * may include unrelated words (shared buckets, rare hash collisions); the caller checks each one with a real edit
 * distance, so that costs a little time and never a wrong answer.
 */
internal class DeleteIndex private constructor(
    private val starts: IntArray,
    private val ids: IntArray,
) {
    private val mask = starts.size - 2

    /** Heap held by the index, in bytes (the two arrays). */
    val bytes: Long get() = 4L * (starts.size + ids.size)

    /** Number of (delete, word) entries. */
    val entries: Int get() = ids.size

    /**
     * Ids of the words that may be within [maxEdits] (1 or 2) of [key], each once, in no particular order.
     * Words shorter than [LONG_WORD] are only found when they are one edit away.
     */
    fun candidates(key: String, maxEdits: Int): IntArray {
        val hashes = IntArray(deleteCount(minOf(key.length, PREFIX), maxEdits))
        val n = deletes(key, maxEdits, hashes)
        val seen = IntSet(64)
        for (k in 0 until n) {
            val b = hashes[k] and mask
            for (p in starts[b] until starts[b + 1]) seen.add(ids[p])
        }
        return seen.toArray()
    }

    /** Open-addressing set of non-negative ints, just big enough for one lookup's candidates. */
    private class IntSet(capacity: Int) {
        private var keys = IntArray(capacity).also { it.fill(-1) }
        private var size = 0

        fun add(v: Int) {
            if (size * 2 >= keys.size) grow()
            var i = mix(v) and (keys.size - 1)
            while (true) {
                val k = keys[i]
                if (k == v) return
                if (k < 0) { keys[i] = v; size++; return }
                i = (i + 1) and (keys.size - 1)
            }
        }

        private fun grow() {
            val old = keys
            keys = IntArray(old.size * 2).also { it.fill(-1) }
            size = 0
            for (k in old) if (k >= 0) add(k)
        }

        fun toArray(): IntArray {
            val out = IntArray(size)
            var n = 0
            for (k in keys) if (k >= 0) out[n++] = k
            return out
        }
    }

    companion object {
        /** Only this many leading letters of a word are indexed. */
        const val PREFIX = 7

        /** Words at least this long are filed under two deletes; shorter ones under one. */
        const val LONG_WORD = 5

        private val lock = Any()
        private var cachedFor = WeakReference<Dictionary>(null)
        private var cached = WeakReference<DeleteIndex>(null)

        /**
         * The index for [dict], shared while something still uses the one built last for the same dictionary. Held
         * weakly: an index is the biggest thing a language needs, and this must not keep one alive (or its
         * dictionary) after the language was let go.
         */
        fun of(dict: Dictionary): DeleteIndex = synchronized(lock) {
            cached.get()?.takeIf { cachedFor.get() === dict }
                ?: build(dict).also { cached = WeakReference(it); cachedFor = WeakReference(dict) }
        }

        /** Builds the index for every word of [dict] that may be suggested (offensive words are left out). */
        fun build(dict: Dictionary): DeleteIndex {
            val words = arrayOfNulls<String>(dict.size)
            var total = 0L
            for (i in 0 until dict.size) {
                if (dict.isOffensive(i)) continue
                val w = dict.key(i)
                if (w.length >= TypingCost.MAX_LEN) continue
                words[i] = w
                total += deleteCount(minOf(w.length, PREFIX), maxEditsFor(w.length))
            }
            // One pass collects (bucket hash, word id) pairs, a counting sort then groups them by bucket.
            val pairHash = IntArray(total.toInt())
            val pairId = IntArray(total.toInt())
            val buf = IntArray(deleteCount(PREFIX, 2))
            var n = 0
            for (i in 0 until dict.size) {
                val w = words[i] ?: continue
                val k = deletes(w, maxEditsFor(w.length), buf)
                java.util.Arrays.sort(buf, 0, k)
                for (j in 0 until k) {
                    if (j > 0 && buf[j] == buf[j - 1]) continue
                    pairHash[n] = buf[j]
                    pairId[n] = i
                    n++
                }
            }
            val buckets = Integer.highestOneBit(maxOf(n, 2))
            val mask = buckets - 1
            val starts = IntArray(buckets + 1)
            for (p in 0 until n) starts[(pairHash[p] and mask) + 1]++
            for (b in 1..buckets) starts[b] += starts[b - 1]
            val fill = starts.copyOf(buckets)
            val ids = IntArray(n)
            for (p in 0 until n) ids[fill[pairHash[p] and mask]++] = pairId[p]
            return DeleteIndex(starts, ids)
        }

        private fun maxEditsFor(len: Int) = if (len >= LONG_WORD) 2 else 1

        /** How many delete strings [deletes] makes for a prefix of length [len]. */
        private fun deleteCount(len: Int, maxEdits: Int): Int =
            1 + len + if (maxEdits >= 2) len * (len - 1) / 2 else 0

        /**
         * Hashes of the first [PREFIX] letters of [word] with 0, 1 and (when [maxEdits] is 2) 2 letters deleted, into
         * [out]. Returns how many were written; the same string can appear twice (for example "aab" minus either "a").
         */
        private fun deletes(word: String, maxEdits: Int, out: IntArray): Int {
            val len = minOf(word.length, PREFIX)
            var n = 0
            out[n++] = hash(word, len, -1, -1)
            for (i in 0 until len) {
                if (i > 0 && word[i] == word[i - 1]) continue
                out[n++] = hash(word, len, i, -1)
            }
            if (maxEdits >= 2) for (i in 0 until len) for (j in i + 1 until len) out[n++] = hash(word, len, i, j)
            return n
        }

        /** FNV-1a over the first [len] chars of [s] skipping positions [skip1] and [skip2], then mixed for bucketing. */
        private fun hash(s: String, len: Int, skip1: Int, skip2: Int): Int {
            var h = -0x7ee3623b // FNV offset basis 0x811c9dc5
            for (k in 0 until len) {
                if (k == skip1 || k == skip2) continue
                h = (h xor s[k].code) * 0x01000193
            }
            return mix(h)
        }

        /** MurmurHash3's 32-bit finaliser: spreads every input bit over the low bits used as a bucket number. */
        private fun mix(x: Int): Int {
            var h = x
            h = h xor (h ushr 16)
            h *= -0x7a143595 // 0x85ebca6b
            h = h xor (h ushr 13)
            h *= -0x3d4d51cb // 0xc2b2ae35
            return h xor (h ushr 16)
        }
    }
}
