package com.markfoundry.keyboard.engine

import java.io.File
import java.io.IOException

/**
 * One entry of the clipboard history as the page shows it. Deliberately not a data class: its text must never reach a
 * log through a stray toString.
 */
class Clip(val id: Long, val text: String, val pinned: Boolean)

/**
 * What the user copied, newest first: at most [MAX_ITEMS] clips that expire [EXPIRY_MS] after they were copied, plus up
 * to [MAX_PINS] pinned ones that never expire and never count towards that cap. Everything is in memory except the
 * pins, which live in a private file (written whole to a temporary file, then renamed) until the user unpins them, and
 * the key of the last copy looked at (a number, never text) in [SEEN_FILE_NAME] beside it.
 *
 * A copy is told apart by its [key], the timestamp of the phone's primary clip. Seeing the same clip again changes
 * nothing, so an item the user swiped away, cleared or let expire does not come back from the unchanged clipboard; only a
 * new copy, with a new key, does. That key is saved, so this holds after the keyboard restarts too. Times are a
 * monotonic clock the caller supplies, so a changed phone clock neither expires nor extends anything. The rules for
 * whether a copy may be recorded at all are in the companion, as plain functions.
 */
class ClipboardHistory(private val file: File?) {
    private class Entry(val id: Long, var key: Long, val text: String, var addedAt: Long, var pinned: Boolean)

    private val entries = ArrayList<Entry>() // newest first
    private var nextId = 1L
    private var lastKey = NO_KEY
    private var pinsDirty = false
    private var seenDirty = false
    /** Whether [load] has run; there is nothing to read without a file. */
    private var loaded = file == null

    /** True also until [load] has run: nothing is decided about a copy before the last one seen is known. */
    @Synchronized fun isSeen(key: Long) = !loaded || key == lastKey

    /** A copy that was looked at and not recorded (a password field, the switch off): it is not looked at again. */
    @Synchronized fun markSeen(key: Long) = see(key)

    private fun see(key: Long) {
        if (key != lastKey) { lastKey = key; seenDirty = true }
    }

    /**
     * Records a copy, [nowMs] on the monotonic clock. A copy of text already in the list moves it to the top (a pin stays
     * pinned). False, with nothing changed, when this copy was seen before or the text is blank or too long.
     */
    @Synchronized
    fun add(key: Long, text: String, nowMs: Long): Boolean {
        if (key == lastKey) return false
        see(key)
        if (text.isBlank() || text.length > MAX_CHARS) return false
        val at = entries.indexOfFirst { it.text == text }
        val e = if (at >= 0) entries.removeAt(at).also { it.key = key; it.addedAt = nowMs } else Entry(nextId++, key, text, nowMs, false)
        entries.add(0, e)
        if (e.pinned) pinsDirty = true
        expire(nowMs)
        return true
    }

    /** The pinned clips, then the rest, each newest first. */
    @Synchronized
    fun items(nowMs: Long): List<Clip> {
        expire(nowMs)
        return (entries.filter { it.pinned } + entries.filter { !it.pinned }).map { Clip(it.id, it.text, it.pinned) }
    }

    /** The key of the copy that put [id] on top, or [NO_KEY] when it is a pin from an earlier run. */
    @Synchronized fun keyOf(id: Long): Long = entries.firstOrNull { it.id == id }?.key ?: NO_KEY

    @Synchronized fun textOf(id: Long): String? = entries.firstOrNull { it.id == id }?.text

    @Synchronized fun isPinned(id: Long) = entries.any { it.id == id && it.pinned }

    enum class Pin { PINNED, FULL, MISSING }

    @Synchronized
    fun pin(id: Long, nowMs: Long): Pin {
        expire(nowMs)
        val e = entries.firstOrNull { it.id == id } ?: return Pin.MISSING
        if (e.pinned) return Pin.PINNED
        if (entries.count { it.pinned } >= MAX_PINS) return Pin.FULL
        e.pinned = true
        pinsDirty = true
        return Pin.PINNED
    }

    /** An unpinned clip lives another hour from now, so it is the newest of the unpinned ones and the cap takes another. */
    @Synchronized
    fun unpin(id: Long, nowMs: Long) {
        val at = entries.indexOfFirst { it.id == id && it.pinned }
        if (at < 0) return
        val e = entries.removeAt(at)
        e.pinned = false
        e.addedAt = nowMs
        entries.add(0, e)
        pinsDirty = true
        expire(nowMs)
    }

    @Synchronized
    fun remove(id: Long) {
        val at = entries.indexOfFirst { it.id == id }
        if (at < 0) return
        if (entries.removeAt(at).pinned) pinsDirty = true
    }

    @Synchronized fun clearUnpinned() { entries.removeAll { !it.pinned } }

    /** Everything goes, pins too, and so does their file. The last copy seen stays remembered, so it does not return. */
    @Synchronized
    fun clearAll() {
        entries.clear()
        file?.delete()
    }

    @Synchronized
    fun pinCount() = entries.count { it.pinned }

    private fun expire(nowMs: Long) {
        entries.removeAll { !it.pinned && nowMs - it.addedAt >= EXPIRY_MS }
        var unpinned = entries.count { !it.pinned }
        for (i in entries.indices.reversed()) {
            if (unpinned <= MAX_ITEMS) break
            if (!entries[i].pinned) { entries.removeAt(i); unpinned-- }
        }
    }

    /** Reads the pins back, newest first, and the last copy seen. A missing or unreadable file means none. */
    @Synchronized
    fun load() {
        val f = file ?: return
        try {
            seenFile(f).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull()?.let { if (lastKey == NO_KEY) lastKey = it }
            if (!f.isFile) return
            val lines = f.readLines()
            for (line in if (lines.firstOrNull() == HEADER) lines.drop(1) else lines) {
                if (line.isEmpty() || pinCount() >= MAX_PINS) continue
                val text = unescape(line)
                if (text.isBlank() || text.length > MAX_CHARS) continue
                val e = entries.firstOrNull { it.text == text }
                if (e != null) e.pinned = true else entries.add(Entry(nextId++, NO_KEY, text, 0L, true))
            }
        } catch (_: IOException) { /* an unreadable file leaves what was read so far */ } finally { loaded = true }
    }

    /**
     * Writes the last copy seen and the pins, each when it changed; with no pins left their file is removed, so no clip
     * stays on disk. Clearing never removes the last copy seen, so a cleared clip does not return after a restart.
     */
    @Synchronized
    fun save() {
        val f = file ?: return
        if (seenDirty) try {
            seenFile(f).writeText(lastKey.toString())
            seenDirty = false
        } catch (_: IOException) { /* tried again at the next save */ }
        if (!pinsDirty) return
        val pins = entries.filter { it.pinned }
        if (pins.isEmpty()) { f.delete(); pinsDirty = false; return }
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            tmp.bufferedWriter().use { w ->
                w.write("$HEADER\n")
                pins.forEach { w.write(escape(it.text)); w.write("\n") }
            }
            if (tmp.renameTo(f)) pinsDirty = false
        } catch (_: IOException) {
            tmp.delete() // the pins stay in memory and the next save tries again
        }
    }

    companion object {
        const val FILE_NAME = "clip_pins.txt"
        /** The key of the last copy looked at, beside the pins file. */
        const val SEEN_FILE_NAME = "clip_seen.txt"
        const val MAX_ITEMS = 30
        const val MAX_PINS = 20
        const val MAX_CHARS = 5000
        const val EXPIRY_MS = 60 * 60_000L
        /** How far a copy's time may be ahead of the phone's clock before it is not believed. */
        const val SKEW_MS = 60_000L
        const val NO_KEY = Long.MIN_VALUE
        private const val HEADER = "#v1"

        private fun seenFile(pins: File) = File(pins.parentFile, SEEN_FILE_NAME)

        private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")

        private fun unescape(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    out.append(when (s[i + 1]) { 'n' -> '\n'; 'r' -> '\r'; else -> s[i + 1] })
                    i += 2
                } else { out.append(c); i++ }
            }
            return out.toString()
        }

        /**
         * Whether a copy goes into the history. The "Clipboard in the Bar" switch plays no part. While no field is open
         * only the switch, the sensitive mark, the length and the lock count; with one open, a password or incognito
         * field ([remember] false) records nothing either.
         */
        fun shouldRecord(historyOn: Boolean, fieldOpen: Boolean, remember: Boolean, sensitive: Boolean, length: Int, locked: Boolean): Boolean =
            historyOn && !locked && !sensitive && length in 1..MAX_CHARS && (!fieldOpen || remember)

        /** Whether the page, and the way into it, may be offered: never while the phone is locked or in a password field. */
        fun canShow(historyOn: Boolean, locked: Boolean, password: Boolean) = historyOn && !locked && !password

        /**
         * The monotonic time a copy counts as having been made, from the age its own timestamp gives it when first seen.
         * A small clock disagreement counts as just now; a copy older than the expiry, or from further ahead than
         * [SKEW_MS], is not believed and gives null.
         */
        fun recordedAtMono(clipTimestamp: Long, wallNow: Long, monoNow: Long): Long? {
            val age = wallNow - clipTimestamp
            if (age >= EXPIRY_MS || age < -SKEW_MS) return null
            return monoNow - age.coerceAtLeast(0L)
        }
    }
}
