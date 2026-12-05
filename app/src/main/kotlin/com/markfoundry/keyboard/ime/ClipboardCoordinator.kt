package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.Clip
import com.markfoundry.keyboard.engine.ClipboardHistory
import com.markfoundry.keyboard.ui.ClipboardHost

/** What the phone's primary clip says about itself: its timestamp, the sensitive mark, and a way to read its plain text (null when it has none), asked for only when the text may be recorded. */
class ClipSnap(val key: Long, val sensitive: Boolean, val text: () -> String?)

/**
 * Ties the [history] to the rest of the keyboard without touching Android itself, so the rules can be tested: which
 * copies are recorded (see [ClipboardHistory.shouldRecord]), and what the clipboard page may show and do. Everything the
 * phone has to say comes in through the functions given here, each asked afresh every time.
 *
 * [field] is the open text field's rules, or null while none is open. [paste] types a clip in (given its text and the
 * key of the copy that made it); [save] writes the pins, off the main thread.
 */
class ClipboardCoordinator(
    private val history: ClipboardHistory,
    private val read: () -> ClipSnap?,
    private val historyOn: () -> Boolean,
    private val locked: () -> Boolean,
    private val field: () -> FieldConfig?,
    private val paste: (String, Long) -> Boolean,
    private val save: () -> Unit,
    private val wallMs: () -> Long,
    private val monoMs: () -> Long,
) : ClipboardHost {

    /**
     * Looks at the phone's current copy: records it when it is new and allowed, and otherwise remembers it was looked at.
     * True when the list changed. Called on every change of the primary clip and when a field opens. Either way the copy
     * is saved as seen, so a restart does not bring back what was swiped away or never recorded.
     */
    fun record(): Boolean {
        val snap = read() ?: return false
        if (history.isSeen(snap.key)) return false
        val f = field()
        val text = if (historyOn() && !snap.sensitive) snap.text() else null
        val added = text != null &&
            ClipboardHistory.shouldRecord(historyOn(), f != null, f?.remember ?: true, snap.sensitive, text.length, locked()) &&
            ClipboardHistory.recordedAtMono(snap.key, wallMs(), monoMs())?.let { history.add(snap.key, text, it) } == true
        if (!added) history.markSeen(snap.key)
        save()
        return added
    }

    /** Settings turned the history off: what was not pinned goes from memory at once. */
    fun historyOff() = history.clearUnpinned()

    /** Settings cleared the history: pins too, in memory and on disk. */
    fun forget() = history.clearAll()

    override fun available() = field()?.let { ClipboardHistory.canShow(historyOn(), locked(), it.password) } == true

    override fun items(): List<Clip> = if (available()) history.items(monoMs()) else emptyList()

    override fun pick(id: Long): Boolean {
        if (!available()) return false
        val text = history.textOf(id) ?: return false
        return paste(text, history.keyOf(id))
    }

    override fun togglePin(id: Long): Boolean {
        if (!available()) return false
        val now = monoMs()
        val ok = if (history.isPinned(id)) { history.unpin(id, now); true } else history.pin(id, now) != ClipboardHistory.Pin.FULL
        save()
        return ok
    }

    override fun remove(id: Long) {
        if (!available()) return
        history.remove(id)
        save()
    }

    override fun clear() {
        if (available()) history.clearUnpinned()
    }
}
