package com.markfoundry.keyboard

import com.markfoundry.keyboard.ime.Editor
import com.markfoundry.keyboard.ime.KeyboardUi
import com.markfoundry.keyboard.ime.Scheduler
import com.markfoundry.keyboard.ui.Shift

/**
 * A text field in memory. Mirrors what the real InputConnection does for the calls the controller makes, and can
 * misbehave the way real apps do: hold a selection, refuse characters, and report the cursor late, merged or never.
 *
 * Every edit queues the cursor report an app would send. A test hands them to the controller with [deliver] (all, in
 * order), [deliverLast] (only the newest, as an app that merges them does) or throws them away with [dropUpdates].
 */
class FakeEditor : Editor {
    val text = StringBuilder()
    /** The caret, or the end of the selection while [selStart] differs from it. */
    var cursor = 0
        set(v) { field = v; selStart = v }
    var selStart = 0
    var lastAction = -1
    /** False models an app whose text connection is not ready: reads fail and cap mode says nothing. */
    var ready = true
    /** Some apps answer a read they cannot serve with an empty string instead of nothing. */
    var emptyWhenNotReady = false
    /** Characters the field refuses (an input filter), and the most it will hold (maxLength). */
    var reject: (Char) -> Boolean = { false }
    var maxLength = Int.MAX_VALUE
    var lineMoves = 0
    /** Arrow key events sent sideways. At either end of a real field these can move focus to another control. */
    var arrowKeys = 0
    var capWords = false // the field asks for a capital on every word (TYPE_TEXT_FLAG_CAP_WORDS)

    val updates = ArrayDeque<Pair<Int, Int>>()
    private var batching = 0
    private var changedInBatch = false

    fun select(from: Int, to: Int) { cursor = to; selStart = from }

    private fun report() {
        if (batching > 0) { changedInBatch = true; return }
        updates.addLast(selStart to cursor)
    }

    /** Every commit call in order, as sent (a word and its space may arrive as two). */
    val commits = mutableListOf<String>()

    override fun commit(text: String) {
        commits += text
        val room = maxLength - (this.text.length - (cursor - selStart))
        val accepted = text.filterNot(reject).take(maxOf(0, room))
        if (accepted.isEmpty() && selStart == cursor) return // nothing changed, so the app reports nothing
        this.text.replace(selStart, cursor, accepted)
        cursor = selStart + accepted.length
        report()
    }

    override fun deleteBefore(n: Int) {
        val from = maxOf(0, selStart - n)
        if (from == selStart) return
        val kept = cursor - selStart
        text.delete(from, selStart)
        cursor = from + kept
        selStart = from
        report()
    }

    override fun backspace() {
        if (selStart != cursor) { text.delete(selStart, cursor); cursor = selStart; report() }
        else if (cursor > 0) { text.deleteCharAt(cursor - 1); cursor--; report() }
    }

    /** How many times the controller read the field. */
    var reads = 0
    override fun textBefore(n: Int): String? {
        reads++
        return when {
            !ready -> if (emptyWhenNotReady) "" else null
            else -> text.substring(maxOf(0, selStart - n), selStart)
        }
    }
    override fun textAfter(n: Int): String? {
        reads++
        return when {
            !ready -> if (emptyWhenNotReady) "" else null
            else -> text.substring(cursor, minOf(text.length, cursor + n))
        }
    }
    override fun enter() = commit("\n")
    override fun action(id: Int) { lastAction = id }
    override fun capsMode(): Int {
        if (!ready) return 0
        val before = text.substring(0, selStart)
        if (capWords && (before.isEmpty() || before.last().isWhitespace())) return 1
        return if (before.isEmpty() || before.endsWith(". ") || before.endsWith("? ") || before.endsWith("! ") || before.endsWith("\n")) 1 else 0
    }
    override fun moveCursor(steps: Int) { arrowKeys += Math.abs(steps); cursor = (cursor + steps).coerceIn(0, text.length); report() }
    override fun moveCursorLines(lines: Int) { lineMoves += lines }
    /** Whether the field takes pictures, and how many were pasted. */
    var takesImages = false
    var imagesPasted = 0
    override fun pasteImage(): Boolean { if (takesImages) imagesPasted++; return takesImages }
    override fun setSelection(start: Int, end: Int) {
        val a = start.coerceIn(0, text.length); val b = end.coerceIn(0, text.length)
        if (a == selStart && b == cursor) return
        cursor = maxOf(a, b); selStart = minOf(a, b); report() // the cursor setter resets selStart, so it goes first
    }

    override fun batch(block: () -> Unit) {
        batching++
        try { block() } finally {
            if (--batching == 0 && changedInBatch) { changedInBatch = false; report() }
        }
    }

    /** The user taps somewhere else in the field. */
    fun userMovesCursor(to: Int) { cursor = to; report() }

    fun deliver(to: (Int, Int) -> Unit) { while (updates.isNotEmpty()) updates.removeFirst().let { to(it.first, it.second) } }
    fun deliverLast(to: (Int, Int) -> Unit) { val last = updates.lastOrNull(); updates.clear(); last?.let { to(it.first, it.second) } }
    fun dropUpdates() = updates.clear()
}

class FakeUi : KeyboardUi {
    var current = Shift.OFF
    var bar = arrayOfNulls<String>(3)
    var boldCenter = false
    /** Every bar the keyboard showed, oldest first. */
    val history = ArrayList<List<String?>>()
    override fun setShift(state: Int) { current = state }
    override fun setSuggestions(left: String?, center: String?, right: String?, boldCenter: Boolean) {
        bar = arrayOf(left, center, right)
        this.boldCenter = boldCenter
        history += listOf(left, center, right)
    }

    var clipShown: String? = null
    var clipIsImage = false
    var clipIsCode = false
    override fun setClip(label: String?, image: Boolean, code: Boolean) { clipShown = label; clipIsImage = image; clipIsCode = code }

    var lettersAgainCount = 0
    override fun lettersAgain() { lettersAgainCount++ }

    var searching = false
    var query = ""
    var matches: List<String> = emptyList()
    override fun setEmojiSearch(active: Boolean, query: String, results: List<String>) { searching = active; this.query = query; matches = results }
}

/** Runs everything at once, on the calling thread: the keyboard as it behaves on an idle, fast phone. */
class SyncScheduler : Scheduler {
    val delayed = ArrayList<() -> Unit>()
    override fun background(block: () -> Unit) = block()
    override fun main(block: () -> Unit) = block()
    override fun mainDelayed(delayMs: Long, block: () -> Unit) { delayed += block }
    fun runDelayed() { val todo = delayed.toList(); delayed.clear(); todo.forEach { it() } }
}

/**
 * Runs nothing until told to, so a test decides how far the worker thread has got when the next key arrives. Work
 * posted to the main thread only ever comes from a background block, as in the service.
 */
class ManualScheduler : Scheduler {
    val worker = ArrayDeque<() -> Unit>()
    val mainQueue = ArrayDeque<() -> Unit>()
    val delayed = ArrayList<() -> Unit>()
    override fun background(block: () -> Unit) { worker.addLast(block) }
    override fun main(block: () -> Unit) { mainQueue.addLast(block) }
    override fun mainDelayed(delayMs: Long, block: () -> Unit) { delayed += block }

    /** The worker finishes its next [n] jobs; their results wait for the main thread. */
    fun runWorker(n: Int = Int.MAX_VALUE) { var left = n; while (left-- > 0 && worker.isNotEmpty()) worker.removeFirst()() }
    fun runMain() { while (mainQueue.isNotEmpty()) mainQueue.removeFirst()() }
    /** Everything settles: the worker catches up and the main thread handles every result. */
    fun settle() { while (worker.isNotEmpty() || mainQueue.isNotEmpty()) { runWorker(); runMain() } }
    fun runDelayed() { val todo = delayed.toList(); delayed.clear(); todo.forEach { it() } }
}
