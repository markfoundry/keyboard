package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.Trace
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.GlideMatcher
import com.markfoundry.keyboard.engine.LanguageSpec
import com.markfoundry.keyboard.engine.Languages
import com.markfoundry.keyboard.engine.Result
import com.markfoundry.keyboard.engine.Suggester
import com.markfoundry.keyboard.engine.UserWords
import com.markfoundry.keyboard.ui.Shift

/**
 * All the typing rules: shift and auto-capital, autocorrect with undo, text replacement, double-space full stop, smart
 * space, smart punctuation, deleting by word, next-word suggestions, emoji search and glide typing. It never touches Android classes, so it is unit-tested
 * against a fake text field.
 *
 * The word being typed is committed to the field as it goes (no underlined composing text). [word] is our own copy of
 * it, kept in step with the field and re-read from the field whenever the cursor moves under us. [prevWord] and
 * [atSentenceStart] describe what came before it, for next-word prediction.
 *
 * Threads: every method and all state here belong to the main thread. Only lookups run in [Scheduler.background],
 * and they touch nothing of ours except the two sequence numbers marked volatile. [suggester] and [glide] are asked
 * for inside the background block, when the lookup really runs, so a language switch is never answered by the old
 * language; both must therefore be safe to call from any thread. [words] (what the user taught the keyboard in the
 * language being typed) and [lang] are asked for on the main thread, each time they are needed.
 *
 * Order: a glided word is typed when its match comes back from the worker. Keys pressed in between wait in [held]
 * and run right after it, so the word always lands before them.
 */
class InputController(
    private val editor: Editor,
    private val ui: KeyboardUi,
    private val suggester: () -> Suggester?,
    private val glide: () -> GlideMatcher?,
    private val emoji: () -> EmojiIndex?,
    private val words: () -> UserWords,
    private val scheduler: Scheduler,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val replacements: TextReplacements = TextReplacements(null),
    private val lang: () -> LanguageSpec = { Languages.ENGLISH },
    /** Writes the learned words of every language; without it only the current one is saved. */
    private val saveWords: (() -> Unit)? = null,
) {
    /** One language, one set of learned words. */
    constructor(
        editor: Editor, ui: KeyboardUi, suggester: () -> Suggester?, glide: () -> GlideMatcher?, emoji: () -> EmojiIndex?,
        user: UserWords, scheduler: Scheduler, clock: () -> Long = { System.currentTimeMillis() },
        replacements: TextReplacements = TextReplacements(null),
    ) : this(editor, ui, suggester, glide, emoji, { user }, scheduler, clock, replacements)

    private val user: UserWords get() = words()

    /**
     * What Delete puts back. [replacement] and [boundary] are exactly what went into the field. [punct] is a smart
     * punctuation change, which swaps characters and leaves the word alone.
     * [learn] is false for a text replacement: taking one back says nothing about whether the shortcut is a word.
     */
    private class Undo(
        val original: String, val replacement: String, val boundary: String, val punct: Boolean = false, val learn: Boolean = true,
    )

    /** What a space will put in place of the word being typed. A [phrase] is the user's own text and goes in untouched. */
    private class Fix(val text: String, val phrase: Boolean)

    /**
     * The word a glide just typed ([lead] is the space it added before it, [tail] the one after it, both empty where the
     * field takes no spaces) and the matcher's other readings of the path.
     */
    private class GlideFix(val lead: String, val text: String, val alts: List<String>, val tail: String)

    private var field = FieldConfig.PLAIN
    var shift = Shift.OFF
        private set
    /** A finger is resting on shift while another types: capitals until it lifts, whatever [shift] was before. */
    private var shiftHeld = false
    private var shiftBeforeHold = Shift.OFF

    private val word = StringBuilder()
    private var prevWord: String? = null
    private var atSentenceStart = false
    /**
     * A letter or digit stands right after the cursor: the cursor is inside a word ("hel|lo") or at its start, and
     * [word] is only the part before it. Replacing that part would cut the word in two, so here nothing is corrected,
     * replaced or learned, and the bar offers no completions (it stays empty while a word part is being typed; with
     * nothing typed the next-word guesses stay, since a tap on one only inserts). Read with the word in [resync]; our
     * own edits never change what follows the cursor, so it holds until the cursor moves.
     */
    private var insideWord = false
    /** [shift] is on because auto-capital turned it on, not because the user pressed the key. */
    private var autoShift = false
    /** Input restarted while a shift the user tapped was on: it is left alone until it is used or changed. */
    private var tappedShiftKept = false
    /**
     * The word being typed got its first capital from auto-capital (a field that capitalises every word does that
     * mid-sentence too): the user did not choose it, so the word is corrected like one that starts a sentence.
     */
    private var autoCapital = false
    private var undo: Undo? = null
    private var keepAsTyped: String? = null
    private var lastResult: Result? = null
    private var lastSpaceAt = 0L
    private var lastKeyWasSpace = false
    private var lastShiftTapAt = 0L
    private var spaceAfterPick = false
        set(value) { field = value; if (!value) phantomSpace = false } // whatever ends the pick ends its pending space too

    /**
     * A guess picked in the middle of a line found a space already after the cursor, so it typed none. The cursor sits
     * against the picked word; the space is typed first by whatever goes in next (a letter, a glide, another pick) and
     * is simply not typed by a comma or a full stop, which attach to the word. Reads of the text before the cursor
     * count it as there, so the picked word is never taken for one still being typed.
     */
    private var phantomSpace = false
    private var needsStartupCheck = false

    // Where we believe the cursor is. Updates from the app that match an edit we just made are ours; anything else
    // means the user moved the cursor (or the app changed the text) and the word must be re-read.
    private var cursor = -1
    private var selStart = -1
    private var selActive = false
    private val expected = ArrayDeque<Int>()
    /** The app has told us where its cursor is at least once in this field, so it will also tell us when the user moves it. */
    private var selReported = false
    // Apps may never report an edit, or refuse it. Once typing pauses the word is checked against the field.
    private var lastEditAt = 0L
    private var lastBackspaceAt = 0L
    private var reconcileArmed = false

    private val slotTexts = arrayOfNulls<String>(3)
    private var literalSlot = -1
    private var literalLearns = false
    private var verbatimSlot = -1
    /** The bar slot showing an emoji for the word being typed, or -1. Tapping it swaps the word for the emoji. */
    private var emojiSlot = -1
    /** The bar shows the matches for a shortcode (":smi"): every slot is an emoji, and a tap swaps ":smi" for it. */
    private var shortcodeShown = false
    /** A ":" was typed or found just before the word. Only a hint: [shortcodeQuery] looks at the field before it is used. */
    private var colonHint = false
    private val altSlot = BooleanArray(3)
    // What was just copied, offered in the bar while no word is being typed, until [clipUntil] or until it is pasted.
    private var clip: String? = null
    private var clipImage = false
    /** [clip] is a one-time code: the bar says "Paste code" and never shows the digits. */
    private var clipCode = false
    private var clipUntil = 0L
    /** Told when a bar emoji was typed, so the service can add it to the recents. */
    var emojiPicked: (String) -> Unit = {}

    /** Bumped on the main thread only; the worker reads them to skip lookups nobody is waiting for any more. */
    @Volatile private var suggestSeq = 0
    @Volatile private var progressSeq = 0
    private var glideActive = false
    /** The glide whose match is still on the worker (0 when none), and the keys waiting behind it. */
    private var pendingGlide = 0
    private var glideIds = 0
    private val held = ArrayDeque<() -> Unit>()
    /**
     * The pending glide found no word engine (the keyboard's process was just started and the dictionary is still
     * loading): this matches it again, and runs when the engine says it is ready. The glide stays pending meanwhile,
     * so keys wait in [held] behind it, and it is given up at the same timeout as a worker that never answers.
     */
    private var glideWaiting: (() -> Unit)? = null
    private var glideFix: GlideFix? = null

    // The delete swipe: words (then lines) are selected back from [reachAnchor] while the finger moves, and deleted when it lifts.
    private var reachOn = false
    private var reachLive = false
    private var reachAnchor = -1
    private var reachStart = -1
    private var reachText = ""
    private var reachWords = 0
    private var reachLines = 0

    private var emojiSearch = false
    private val emojiQuery = StringBuilder()
    /** What the search bar shows now: the matches, or the recent emoji while nothing is typed. */
    private var emojiResults: List<String> = emptyList()
    /** The recent emoji, newest first. Set by the service; shown when the search is opened and while its box is empty. */
    var recentEmoji: () -> List<String> = { emptyList() }

    private val trackWord get() = field.suggest || field.autocorrect || (field.textReplace && !replacements.isEmpty)

    // ------------------------------------------------------------------ lifecycle

    /**
     * [restarting] is the same field coming back (apps do this constantly): an open emoji search stays open, caps
     * lock stays on and a glided word still on its way is still typed. A new field drops the search silently, because
     * the view resets its own page, and with it the search, when it changes field.
     */
    fun startInput(config: FieldConfig, selStart: Int, selEnd: Int, restarting: Boolean = false) {
        field = config
        word.clear()
        undo = null
        keepAsTyped = null
        lastResult = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        glideFix = null
        progressSeq++
        glideActive = false
        if (!restarting) {
            // Whatever was on its way belonged to the other field.
            pendingGlide = 0
            glideWaiting = null
            held.clear()
            shiftHeld = false
        }
        expected.clear()
        selReported = false
        reachOn = false
        val hadText = restarting && cursor > 0
        cursor = if (selStart >= 0 && selEnd >= 0) selStart else -1
        this.selStart = minOf(selStart, selEnd)
        selActive = selStart >= 0 && selEnd >= 0 && selStart != selEnd
        if (!restarting) clearEmojiSearch()
        distrustStaleStart()
        // Caps lock, a finger resting on shift and a shift the user tapped for the next letter outlive an app
        // restarting input mid-word. An automatic capital does not: it is worked out again from the field.
        val tapped = restarting && shift == Shift.ONCE && !autoShift
        if (!(restarting && (shift == Shift.LOCK || shiftHeld)) && !tapped) setShift(Shift.OFF)
        tappedShiftKept = tapped
        resync()
        Trace.event { "startInput restarting=$restarting hadText=$hadText sel=$selStart,$selEnd track=$trackWord" }
        if (hadText && clearedByApp(selStart, selEnd, "restart")) lettersAgain("app emptied the field (restart)")
        if (!tapped) refreshShift()
        updateSuggestions()
        // The app's text connection may not be ready yet when a field opens (seen on Samsung / Android 17), in which
        // case the reads above failed. Look again once the first update arrives or a moment later.
        needsStartupCheck = true
        scheduler.mainDelayed(STARTUP_RECHECK_MS) { startupCheck() }
    }

    private fun startupCheck() {
        if (!needsStartupCheck) return
        needsStartupCheck = false
        distrustStaleStart()
        resync()
        if (!tappedShiftKept) refreshShift()
        updateSuggestions()
    }

    /**
     * A field that comes back (after a rotation, say) can be handed over with a cursor of 0 that is left from when it
     * was empty. Text before the cursor proves that wrong: the position is then unknown until the app reports it, so
     * it is not taken for the start of a sentence.
     */
    private fun distrustStaleStart() {
        if (cursor != 0 || selActive || selReported) return
        if (editor.textBefore(1).isNullOrEmpty()) return
        cursor = -1
        selStart = -1
    }

    fun finishInput() {
        scheduler.background { saveWords?.invoke() ?: words().save() }
    }

    /**
     * The user changed a typing setting while this field is open. Nothing typed is lost: the word is read again under
     * the new rules.
     */
    fun updateConfig(config: FieldConfig) {
        if (config == field) return
        field = config
        undo = null
        lastResult = null
        glideFix = null
        if (!config.glide) { progressSeq++; glideActive = false }
        if (!config.autoCap && shift == Shift.ONCE && !shiftHeld) setShift(Shift.OFF) // an automatic capital that is no longer wanted
        reread()
    }

    /**
     * The keyboard view was made again (rotation, dark mode) and knows nothing: an open emoji search is dropped, and
     * shift and the suggestions are sent to it again.
     */
    fun onNewView() {
        clearEmojiSearch()
        if (shiftHeld) { // the finger that held shift was on the old view
            shiftHeld = false
            shift = if (shiftBeforeHold == Shift.LOCK) Shift.LOCK else Shift.OFF
        }
        ui.setShift(shift)
        updateSuggestions()
    }

    /**
     * The word engine changed under us: the dictionary finished loading, the language was switched, or the learned
     * words were wiped. Nothing looked up before this may be shown or used.
     */
    fun onEngineReady() {
        lastResult = null
        glideWaiting?.let { glideWaiting = null; it() }
        updateSuggestions()
    }

    /** The app told us where the cursor is. */
    fun onUpdateSelection(newStart: Int, newEnd: Int) {
        selReported = true
        if (newStart == newEnd && expected.isNotEmpty() && expected.contains(newStart)) {
            while (expected.isNotEmpty()) if (expected.removeFirst() == newStart) break
            if (expected.isEmpty()) cursor = newStart
            return
        }
        if (newStart == newEnd && expected.isEmpty() && newStart == cursor && !selActive) {
            if (needsStartupCheck) startupCheck()
            return
        }
        needsStartupCheck = false
        expected.clear()
        val hadText = cursor > 0
        cursor = newStart
        selStart = minOf(newStart, newEnd)
        selActive = newStart != newEnd
        undo = null
        glideFix = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        resync()
        if (hadText && clearedByApp(newStart, newEnd, "update")) lettersAgain("app emptied the field (update)")
        refreshShift()
        updateSuggestions()
    }

    /**
     * The app, not a key of ours, emptied the field: the cursor was past the start and is now at it with nothing around
     * it (a sent message). Reads only where words are tracked, like [resync]; a password field is never looked into.
     */
    private fun clearedByApp(start: Int, end: Int, source: String): Boolean {
        val cleared = trackWord && start == 0 && end == 0 && editor.textBefore(1) == "" && editor.textAfter(1) == ""
        Trace.event { "app-clear check source=$source sel=$start,$end track=$trackWord cleared=$cleared" }
        return cleared
    }

    private fun lettersAgain(reason: String) {
        Trace.event { "letters again: $reason" }
        ui.lettersAgain()
    }

    // ------------------------------------------------------------------ keys

    /** True when [key] has to wait for a glided word that is not typed yet; it runs as soon as the word is in. */
    private fun hold(key: () -> Unit): Boolean {
        if (pendingGlide == 0) return false
        if (held.size < MAX_HELD) held.addLast(key)
        return true
    }

    fun onText(raw: String) {
        if (hold { onText(raw) }) return
        needsStartupCheck = false
        if (emojiSearch) { searchType(raw); return }
        glideFix = null
        if (raw.isEmpty() || raw[0] !in SMART_SPACE_CHARS) flushPhantom() // a comma or full stop attaches to the picked word
        val smart = spaceAfterPick
        spaceAfterPick = false
        val text = if ((shift != Shift.OFF || shiftHeld) && raw.length == 1) lang().upper(raw) else raw // ".com" stays as it is
        lastKeyWasSpace = false
        val edit = if (field.smartPunct && SmartPunctuation.handles(text)) SmartPunctuation.convert(text, before(2), lang().quotes) else null
        if (!trackWord) {
            // Where words are not tracked, a glided word's space is still taken back by what attaches to it: google.com
            if (smart && text.isNotEmpty() && (text[0] in SMART_SPACE_CHARS || text[0] == '/') && before(1) == " ") deleteBefore(1)
            prevWord = null // a key press ends the context a glide followed
            if (edit != null && edit.delete > 0) deleteBefore(edit.delete)
            commit(edit?.text ?: text)
            undo = edit?.let(::punctUndo)
            consumeShift()
            return
        }
        if (isWordPart(text)) {
            // Typed over a selection, the letter may have joined whatever stood before the selection.
            val overSelection = selActive
            commit(edit?.text ?: text)
            if (overSelection) resync() else {
                if (word.isEmpty()) autoCapital = autoShift && shift == Shift.ONCE
                word.append(SmartPunctuation.straighten(text))
            }
            undo = edit?.let(::punctUndo)
            consumeShift()
            updateSuggestions()
        } else {
            boundary(text, smart, edit)
        }
    }

    fun onSpace() {
        if (hold { onSpace() }) return
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) { emojiQuery.append(' '); refreshEmojiSearch(); return }
        glideFix = null
        val now = clock()
        if (field.doubleSpace && lastKeyWasSpace && now - lastSpaceAt < DOUBLE_SPACE_MS && word.isEmpty()) {
            val before = before(2)
            if (before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || before[0] in ")]}\"'”’»")) {
                editor.batch { deleteBefore(1); commit(". ") }
                undo = null
                lastKeyWasSpace = false
                prevWord = null
                atSentenceStart = true
                refreshShift()
                updateSuggestions()
                return
            }
        }
        boundary(" ")
        lastKeyWasSpace = true
        lastSpaceAt = now
    }

    fun onReturn() {
        if (hold { onReturn() }) return
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) { leaveEmojiSearch(); return }
        glideFix = null
        lastKeyWasSpace = false
        finishWord("")
        undo = null
        word.clear()
        if (field.action != 0) {
            editor.action(field.action)
            lettersAgain("action key ${field.action}")
        } else {
            editor.enter()
            if (cursor >= 0) own((if (selActive) selStart else cursor) + 1)
        }
        edited()
        prevWord = null
        atSentenceStart = true
        refreshShift()
        updateSuggestions()
    }

    fun onShift() {
        if (hold { onShift() }) return
        val now = clock()
        val next = when {
            shift == Shift.LOCK -> Shift.OFF
            shift == Shift.ONCE && now - lastShiftTapAt < DOUBLE_TAP_MS && field.capsLock -> Shift.LOCK
            shift == Shift.ONCE -> Shift.OFF
            else -> Shift.ONCE
        }
        lastShiftTapAt = now
        setShift(next)
    }

    /**
     * Shift held down like on a real keyboard. [down] true arrives with the first character typed while a finger
     * rests on shift: capitals from then on. False arrives when that finger lifts: caps lock comes back if it was on,
     * anything else is over (the one capital an automatic or tapped shift promised has been typed).
     */
    fun onShiftHold(down: Boolean) {
        if (hold { onShiftHold(down) }) return
        if (down) {
            if (shiftHeld) return
            shiftHeld = true
            shiftBeforeHold = shift
            if (shift == Shift.OFF) setShift(Shift.ONCE)
        } else if (shiftHeld) {
            shiftHeld = false
            setShift(if (shiftBeforeHold == Shift.LOCK) Shift.LOCK else Shift.OFF)
            refreshShift()
        }
    }

    fun onDelete(byWord: Boolean) {
        if (hold { onDelete(byWord) }) return
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) {
            if (emojiQuery.isEmpty()) leaveEmojiSearch() else { emojiQuery.setLength(emojiQuery.length - 1); refreshEmojiSearch() }
            return
        }
        glideFix = null
        lastKeyWasSpace = false
        val u = undo
        undo = null
        if (u != null && !byWord) {
            if (fieldEndsWith(u.replacement + u.boundary)) { revert(u); return }
            resync() // what we meant to take back is not before the cursor any more: an ordinary delete, from what is there
        }
        if (byWord) { deleteWord(); return }
        val hadWord = word.isNotEmpty()
        editor.backspace()
        lastBackspaceAt = clock()
        if (cursor >= 0) own(if (selActive) selStart else maxOf(0, cursor - 1))
        edited()
        if (hadWord) word.setLength(word.length - 1) else resync()
        if (word.isEmpty()) refreshShift()
        updateSuggestions()
    }

    fun onCursorMove(steps: Int) {
        if (steps == 0 || hold { onCursorMove(steps) }) return
        cursorMoving()
        val target = cursorTarget(steps)
        // Arrow key events only where the position cannot be worked out: at the first or last character they can
        // leave the field for the next control, and a web page may take them for itself.
        if (target == null) { editor.moveCursor(steps); return }
        if (target == cursor) return // already at that end of the field
        editor.setSelection(target, target)
        own(target)
        reread()
    }

    /**
     * Where [steps] characters left (negative) or right of the cursor is, stopping at either end of the field and
     * never inside an emoji or an accented letter; null when it cannot be known: the app never said where its cursor
     * is, text is selected, the field could not be read, or the text there runs right to left (where left is forward).
     * Up and down stay arrow keys, because only the app knows where its lines wrap.
     */
    private fun cursorTarget(steps: Int): Int? {
        if (cursor < 0 || selActive) return null
        // An app that never reports does not report a tap either, so what we believe may be stale: count what is there.
        if (!selReported && (cursor > VERIFY_CURSOR_MAX || editor.textBefore(cursor + 1)?.length != cursor)) return null
        val want = Math.abs(steps) * CLUSTER_MAX
        val text = (if (steps < 0) readBefore(want) else editor.textAfter(want)) ?: return null
        // Nothing after the cursor is the end of the field only if the field can be read at all.
        if (steps > 0 && text.isEmpty() && cursor > 0 && readBefore(1) == null) return null
        if (text.any { val d = Character.getDirectionality(it); d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC }) return null
        val breaks = java.text.BreakIterator.getCharacterInstance()
        breaks.setText(text)
        var i = if (steps < 0) text.length else 0
        repeat(Math.abs(steps)) {
            val next = if (steps < 0) breaks.preceding(i) else breaks.following(i)
            if (next != java.text.BreakIterator.DONE) i = next
        }
        return if (steps < 0) cursor - (text.length - i) else cursor + i
    }

    /** The trackpad moved up or down; negative is up. */
    fun onCursorMoveLines(lines: Int) {
        if (lines == 0 || hold { onCursorMoveLines(lines) }) return
        cursorMoving()
        editor.moveCursorLines(lines)
    }

    private fun cursorMoving() {
        undo = null
        glideFix = null
        lastKeyWasSpace = false
        spaceAfterPick = false
    }

    /** The space a mid-line pick left out goes in now: something is about to be typed against the picked word. */
    private fun flushPhantom() {
        if (!phantomSpace) return
        phantomSpace = false
        commit(" ")
    }

    fun onSuggestion(slot: Int) {
        if (pendingGlide != 0) return // the bar is about to change under the finger
        val picked = slotTexts.getOrNull(slot) ?: return
        needsStartupCheck = false
        if (altSlot[slot]) { replaceGlide(picked); return }
        glideFix = null
        if (shortcodeShown) {
            Trace.event { "shortcode tap slot=$slot length=${word.length}" }
            pickBarEmoji(picked, colon = true)
            return
        }
        if (slot == emojiSlot) { pickBarEmoji(picked); return }
        val typed = word.toString()
        if (typed.isNotEmpty() && !wordInField(typed)) {
            // The word this bar was made for is not before the cursor any more. Replace nothing; show what is there.
            reread()
            return
        }
        undo = null
        lastKeyWasSpace = false
        if (field.learn && slot == literalSlot && literalLearns && isLearnable(typed)) user.learn(lower(typed), 2)
        val text = if (typed.isEmpty()) withShift(picked) else picked
        val shown = if (slot == verbatimSlot) text else display(text)
        // A guess tapped with no word begun follows whatever is there: after a comma, a closing quote or a pasted
        // letter it needs its own space first, exactly as a glided word does.
        flushPhantom()
        val lead = if (typed.isEmpty() && needsSpaceBeforeWord()) " " else ""
        // Picked in the middle of a line, where a space already follows: that is the space after the word, so none is
        // typed (a second one would show). Only where the cursor is known: otherwise the pick's own cursor report is
        // not known as ours and would drop the pending space, so the pick types its space as at the end of a line.
        val spaceFollows = cursor >= 0 && !selActive && editor.textAfter(1) == " "
        editor.batch {
            if (typed.isNotEmpty()) deleteBefore(typed.length)
            commitWord("$lead$shown", if (spaceFollows) "" else " ")
        }
        if (typed.isEmpty()) consumeShift()
        if (slot != verbatimSlot) notePair(text)
        word.clear()
        contextAfter(text)
        spaceAfterPick = !spaceFollows
        phantomSpace = spaceFollows
        refreshShift()
        updateSuggestions()
    }

    // ------------------------------------------------------------------ word handling

    /**
     * Digits, "_" and "@" belong to the word they are typed in ("h3llo", "user_name", "@handle"): such a token is
     * kept whole, and because it is not a plain word it is never autocorrected or learned.
     */
    private fun isTokenChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '@'

    private fun isWordPart(text: String) =
        text.isNotEmpty() && (text.all(::isTokenChar) || (text.length == 1 && SmartPunctuation.isApostrophe(text[0]) && word.isNotEmpty()))

    /** Letters and apostrophes only: the words autocorrect and learning apply to. */
    private fun isPlainWord(w: String) = w.isNotEmpty() && w.all { it.isLetter() || it == '\'' }

    private fun punctUndo(e: SmartPunctuation.Edit) = Undo(e.straight, e.text, "", punct = true)

    /** A word as it goes into the field: curly apostrophes when smart punctuation is on. Lookups keep straight ones. */
    private fun display(w: String) = if (field.smartPunct) SmartPunctuation.curl(w, lang().quotes) else w

    /** Lowercase the way the language being typed does it (Turkish has two of the letter i). */
    private fun lower(s: String) = lang().lower(s)

    private fun isLearnable(w: String) = w.length >= 2 && isPlainWord(w) && !w.endsWith("'")

    private fun withShift(text: String) = when (shift) {
        Shift.ONCE -> lang().capitalise(text)
        Shift.LOCK -> lang().upper(text)
        else -> text
    }

    private fun capLike(typed: String, text: String) = if (typed[0].isUpperCase()) lang().capitalise(text) else text

    /** A lookup on the main thread, for the moment a word is finished before its suggestions came back. */
    private fun lookup(w: String): Result? =
        try { suggester()?.suggest(w, prevWord, atSentenceStart || autoCapital) } catch (e: Exception) { null }

    /** The user's own shortcut for [typed], if this field types them out. Comes before autocorrect. */
    private fun phraseFix(typed: String): Fix? {
        val core = typed.trimEnd('\'')
        if (!field.textReplace || core.isEmpty() || typed == keepAsTyped) return null
        return replacements.lookup(core)?.let { Fix(capLike(core, it), true) }
    }

    /**
     * What autocorrect will turn [typed] into at the next space, given the engine's [result] for it; null when it
     * stays as typed. The bar and the space key both ask here, so the bold suggestion is always what space will do.
     */
    private fun correctionFix(typed: String, result: Result?): Fix? {
        val core = typed.trimEnd('\'')
        if (!field.autocorrect || typed == keepAsTyped || !isPlainWord(core)) return null
        val r = result?.takeIf { it.typed == core }
        r?.autocorrect?.let { return Fix(it, false) }
        // Two words run together ("helloworld"): the engine proposes a split only when no single word fits as well.
        r?.split?.let { (a, b) -> return Fix(capLike(core, "$a $b"), false) }
        // "i" is a word of its own in Italian, Polish and more; only English writes it with a capital.
        if (!lang().english) return null
        return Suggester.fixStandaloneI(core).takeIf { it != core }?.let { Fix(it, false) }
    }

    /**
     * A space, punctuation or an emoji: finish the current word (autocorrect), then insert the character, or what
     * smart punctuation turns it into ([edit]).
     */
    private fun boundary(text: String, smartSpace: Boolean = false, edit: SmartPunctuation.Edit? = null) {
        // A colon takes the space back from a word (Note: ...), not from an emoji: ":eyes" then ":fire" starts a second shortcode.
        if (smartSpace && attachesToGlide(text) && word.isEmpty() && before(1) == " " &&
            (text != ":" || !field.emojiShortcode || before(2).firstOrNull()?.isLetterOrDigit() == true)
        ) deleteBefore(1)
        if (edit != null && edit.delete > 0) deleteBefore(edit.delete) // "--" and "..." follow no word, so none is pending
        if (text == ":" && closeShortcode()) return
        val opens = text == ":" && field.emojiShortcode && word.isEmpty() && colonMayOpen()
        val finished = finishWord(edit?.text ?: text)
        // Undoing an autocorrect wins; otherwise Delete takes the punctuation back to what was typed.
        if (edit != null && undo == null) undo = punctUndo(edit)
        word.clear()
        colonHint = opens
        keepAsTyped = null
        when {
            text == " " -> if (finished.isNotEmpty()) contextAfter(finished)
            text.length == 1 && text[0] in SENTENCE_END -> { prevWord = null; atSentenceStart = true }
            finished.isEmpty() && text.length == 1 && text[0] in QUOTES_AND_BRACKETS -> prevWord = null // ("Hello
            else -> { prevWord = null; atSentenceStart = false }
        }
        refreshShift()
        updateSuggestions()
    }

    private fun attachesToGlide(text: String) =
        text.isNotEmpty() && (text.length == 1 && text[0] in SMART_SPACE_CHARS || field.attachAfterGlide && (text[0] == '/' || text[0] == '.'))

    /** What comes before the cursor once [committed] and a space are in: its last word, or a new sentence ("On my way! "). */
    private fun contextAfter(committed: String) {
        prevWord = null
        atSentenceStart = false
        parseContext("$committed ")
    }

    /** Applies autocorrect and learning to the word being typed and inserts [boundary] after it. Returns the final word. */
    private fun finishWord(boundary: String, mayReread: Boolean = true): String {
        val typed = word.toString()
        if (typed.isEmpty()) {
            undo = null
            if (boundary.isNotEmpty()) commit(boundary)
            return ""
        }
        // Our copy of the word can be wrong: the user moved the cursor and the app never said so, or the field refused
        // a character. Never replace or learn from a word that is not really there: read it again, once.
        val inField = wordInField(typed)
        if (!inField && mayReread) {
            resync()
            lastResult = null
            return finishWord(boundary, mayReread = false)
        }
        // Asked again here: an app that puts letters after the cursor without a report (it completes the word itself)
        // is otherwise only noticed once typing pauses.
        if (insideWord || wordFollows() || shortcodeQuery() != null) {
            // Only the first part of a word is before the cursor, or the word is a shortcode (":smi"): left exactly as it stands.
            undo = null
            if (boundary.isNotEmpty()) commit(boundary)
            return typed
        }
        // A trailing apostrophe closes a quote ('yo'): look the word up without it and keep it after the word.
        val core = typed.trimEnd('\'')
        val tail = typed.substring(core.length)
        var fix = if (inField) phraseFix(typed) else null
        val result = if (inField && fix == null && isPlainWord(core) && (field.autocorrect || field.learn)) {
            lastResult?.takeIf { it.typed == core } ?: lookup(core)
        } else null
        if (inField && fix == null) fix = correctionFix(typed, result)
        if (result != null && fix == null && field.learn && !result.typedValid && isLearnable(core) &&
            (typed == keepAsTyped || !hasStrongCandidate(core, result))
        ) {
            user.learn(lower(core))
        }
        val f = fix
        if (f != null && !f.phrase) notePair(f.text) else if (f == null && result?.typedValid == true) notePair(core)
        val shown = f?.let { (if (it.phrase) it.text else display(it.text)) + display(tail) }
        editor.batch {
            if (shown != null) { deleteBefore(typed.length); commit(shown + boundary) }
            else if (boundary.isNotEmpty()) commit(boundary)
        }
        undo = if (f != null && shown != null && boundary.isNotEmpty()) Undo(typed, shown, boundary, learn = !f.phrase) else null
        return f?.let { it.text + tail } ?: typed
    }

    /**
     * A typo must not become a word just because it was typed twice. When the engine has a correction it trusts, or a
     * suggestion one slip of the finger away, the word is only learned when the user says so: by picking it from the
     * bar or by taking the autocorrect back.
     */
    private fun hasStrongCandidate(core: String, r: Result): Boolean {
        if (r.autocorrect != null || r.split != null) return true
        val key = lower(core)
        return r.items.any { isOneSlipAway(key, lower(it)) }
    }

    /** One letter wrong, missing or extra, or two neighbours swapped. A longer word that merely starts with [typed] is a completion, not a fix. */
    private fun isOneSlipAway(typed: String, other: String): Boolean {
        if (typed == other || Math.abs(typed.length - other.length) > 1) return false
        if (other.length > typed.length && other.startsWith(typed)) return false
        var i = 0
        while (i < typed.length && i < other.length && typed[i] == other[i]) i++
        var a = typed.length
        var b = other.length
        while (a > i && b > i && typed[a - 1] == other[b - 1]) { a--; b-- }
        val left = a - i
        val right = b - i
        return left + right <= 1 || (left == 1 && right == 1) ||
            (left == 2 && right == 2 && typed[i] == other[i + 1] && typed[i + 1] == other[i])
    }

    /** The user's own word pairs: [next] was really written after [prevWord]. */
    private fun notePair(next: String) {
        if (!field.learn || !isPlainWord(next)) return
        // At the start of a field or sentence there is no word before; the empty context still keeps a learned word fresh.
        val prev = prevWord?.takeIf { isPlainWord(it) } ?: ""
        user.noteNext(prev, lower(next))
    }

    /** Delete right after an autocorrect (or a glided word) puts things back, and the keyboard learns the user meant it. */
    private fun revert(u: Undo) {
        editor.batch {
            deleteBefore(u.replacement.length + u.boundary.length)
            if (u.original.isNotEmpty()) commit(if (u.punct) u.original else display(u.original))
        }
        resync() // also brings back the word before it, which the corrected word had replaced as context
        if (!u.punct && u.original.isNotEmpty()) {
            if (word.isEmpty()) word.append(u.original) // the field could not be read
            keepAsTyped = u.original
            // Undoing a case-only fix ("dev" to "Dev") also counts: that is how a lowercase spelling is kept.
            val caseOnly = u.replacement.equals(u.original, ignoreCase = true)
            if (u.learn && field.learn && isLearnable(u.original) && (caseOnly || lookup(u.original)?.typedValid == false)) {
                user.learn(lower(u.original), 2)
            }
        }
        updateSuggestions()
    }

    private fun deleteWord() {
        val before = before(48)
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        if (i < before.length && before[i].isLowSurrogate()) i++ // the look back began in the middle of an emoji
        val n = (before.length - i).coerceAtLeast(1)
        deleteBefore(n)
        reread()
    }

    /**
     * The delete key was swiped left: [words] words back from where the swipe began, then [lines] more lines, are
     * selected, so the finger can still take it back. Where the app does not say where its cursor is, they go at once.
     */
    fun onDeleteReach(words: Int, lines: Int) {
        if (pendingGlide != 0) return
        if (emojiSearch) {
            if (words > 0 && emojiQuery.isNotEmpty()) { emojiQuery.setLength(0); refreshEmojiSearch() }
            return
        }
        if (!reachOn) {
            val text = readBefore(REACH_LOOKBACK) ?: return
            reachOn = true
            reachLive = cursor < 0
            reachAnchor = cursor
            reachStart = cursor
            reachText = text
            reachWords = 0
            reachLines = 0
            undo = null
            glideFix = null
            needsStartupCheck = false
            spaceAfterPick = false
        }
        if (reachLive) {
            while (reachWords < words) { reachWords++; deleteWord() }
            while (reachLines < lines) { reachLines++; deleteLine() }
            return
        }
        val start = reachAnchor - (reachText.length - reachIndex(reachText, words, lines))
        if (start == reachStart) return
        reachStart = start
        editor.setSelection(start, reachAnchor)
    }

    /** The finger lifted: the selected words go, or (when [commit] is false) the cursor goes back where it was. */
    fun onDeleteReachEnd(commit: Boolean) {
        if (!reachOn) return
        reachOn = false
        reachText = ""
        if (reachLive || reachStart == reachAnchor) { reachLive = false; return }
        if (commit) {
            editor.backspace()
            lastBackspaceAt = clock()
            own(reachStart)
            edited()
        } else {
            editor.setSelection(reachAnchor, reachAnchor)
            own(reachAnchor)
        }
        reread()
    }

    /** Where [words] words, then [lines] lines, back from the end of [text] begin. */
    private fun reachIndex(text: String, words: Int, lines: Int): Int {
        var i = text.length
        repeat(words) {
            while (i > 0 && text[i - 1].isWhitespace()) i--
            while (i > 0 && !text[i - 1].isWhitespace()) i--
        }
        repeat(lines) {
            if (i > 0 && text[i - 1] == '\n') i--
            while (i > 0 && text[i - 1] != '\n') i--
        }
        if (i < text.length && text[i].isLowSurrogate()) i++ // the look back began in the middle of an emoji
        return i
    }

    private fun deleteLine() {
        val before = before(REACH_LOOKBACK)
        val i = reachIndex(before, 0, 1)
        deleteBefore((before.length - i).coerceAtLeast(1))
        reread()
    }

    private fun reread() {
        resync()
        refreshShift()
        updateSuggestions()
    }

    /** The field before the cursor, or "" when it cannot be read. For callers that only act on what they find. */
    private fun before(n: Int): String = editor.textBefore(n) ?: ""

    /**
     * The field before the cursor, or null when the read failed. An empty answer while the cursor is known to be past
     * the start is a failed read too (a connection that is not ready says "" on some phones).
     */
    private fun readBefore(n: Int): String? {
        val text = editor.textBefore(n) ?: return null
        return if (text.isEmpty() && cursor > 0) null else text
    }

    /** Whether [text] is really what stands before the cursor (apostrophes straight or curly). */
    private fun fieldEndsWith(text: String): Boolean {
        val read = editor.textBefore(text.length) ?: return false
        return SmartPunctuation.straighten(read) == SmartPunctuation.straighten(text)
    }

    /**
     * Whether our copy of the word being typed matches the field. Backspace travels as a key event, which the app
     * handles in its own time, so right after one the field may still show the deleted character: then our copy,
     * which already left it out, is the one to trust.
     */
    private fun wordInField(typed: String): Boolean {
        if (fieldEndsWith(typed)) return true
        val sinceBackspace = clock() - lastBackspaceAt
        return sinceBackspace in 0 until KEY_EVENT_SETTLE_MS
    }

    /** Re-reads the word under the cursor, and what came before it, from the field. Skipped where we never look. */
    private fun resync() {
        autoCapital = false
        word.clear()
        colonHint = false
        prevWord = null
        atSentenceStart = false
        insideWord = trackWord && wordFollows()
        if (selActive || !trackWord) return
        val before = readBefore(READ_BACK)
        // Nothing could be read: only the very start of the field is known to begin a sentence.
        if (before == null) atSentenceStart = cursor == 0 else applyRead(before)
    }

    /**
     * Whether the cursor has a word character right after it (a letter or digit, "_" or "@", as in teh|_x), or an
     * apostrophe inside a word (don|'t). Unknown counts as no.
     */
    private fun wordFollows(): Boolean {
        val after = editor.textAfter(2) ?: return false
        if (after.isEmpty()) return false
        return isTokenChar(after[0]) || (SmartPunctuation.isApostrophe(after[0]) && after.length > 1 && isTokenChar(after[1]))
    }

    private fun applyRead(read: String) {
        val before = if (phantomSpace) "$read " else read // the space a mid-line pick left out counts as typed
        word.clear()
        prevWord = null
        atSentenceStart = false
        var i = before.length
        while (i > 0 && isWordChar(before, i - 1)) i--
        word.append(SmartPunctuation.straighten(before.substring(i)))
        // A colon right before the word that opens a shortcode, as when deleting back into ":smi".
        colonHint = i >= 1 && before[i - 1] == ':' &&
            (if (i == 1) before.length < READ_BACK else before[i - 2].isWhitespace() || before[i - 2] in OPENERS)
        parseContext(before.substring(0, i))
    }

    private fun isWordChar(s: String, at: Int) =
        isTokenChar(s[at]) || (SmartPunctuation.isApostrophe(s[at]) && at >= 1 && isTokenChar(s[at - 1]))

    /**
     * [text] is everything before the current word. Quotes and brackets count the way the field's auto-capital counts
     * them: a sentence still starts after an opening one, and a closing one after a full stop still ends a sentence.
     */
    private fun parseContext(text: String) {
        // French keeps a no-break space inside its quotes: after "« " the word still follows the opening quote.
        val rest = text.trimEnd('\u00A0', '\u202F').takeIf { it.endsWith('«') } ?: text
        var j = rest.trimEnd { it in QUOTES_AND_BRACKETS }.length
        val quoted = j < rest.length
        var sawSpace = false
        var sawNewline = false
        while (j > 0 && rest[j - 1].isWhitespace()) {
            if (rest[j - 1] == '\n') sawNewline = true
            sawSpace = true
            j--
        }
        if (j == 0 || sawNewline) { atSentenceStart = true; return }
        if (!sawSpace) return
        val end = rest.substring(0, j).trimEnd { it in QUOTES_AND_BRACKETS }
        if (end.isNotEmpty() && end.last() in SENTENCE_END) { atSentenceStart = true; return }
        if (quoted) return
        var k = j
        while (k > 0 && isWordChar(rest, k - 1)) k--
        if (k < j) prevWord = lower(SmartPunctuation.straighten(rest.substring(k, j)))
    }

    // ------------------------------------------------------------------ cursor bookkeeping

    private fun own(newCursor: Int) {
        if (cursor < 0) return
        cursor = newCursor
        selActive = false
        expected.addLast(newCursor)
        if (expected.size > MAX_EXPECTED) expected.removeFirst()
    }

    private fun commit(text: String) {
        editor.commit(text)
        if (cursor >= 0) own((if (selActive) selStart else cursor) + text.length)
        edited()
    }

    /**
     * A word and the space after it go in as two commits. Chrome's address bar drops the trailing space of a single
     * "word ", which left the next word glued on and Delete one letter short; as separate commits the space stays.
     */
    private fun commitWord(word: String, space: String) {
        commit(word)
        if (space.isNotEmpty()) commit(space)
    }

    private fun deleteBefore(n: Int) {
        editor.deleteBefore(n)
        if (cursor >= 0) own(cursor - n)
        edited()
    }

    /** We changed the field: once typing has paused, check that it took the change the way we think it did. */
    private fun edited() {
        lastEditAt = clock()
        if (reconcileArmed) return
        reconcileArmed = true
        scheduler.mainDelayed(RECONCILE_MS) { reconcileWhenQuiet() }
    }

    private fun reconcileWhenQuiet() {
        val wait = RECONCILE_MS - (clock() - lastEditAt)
        if (wait > 0 && wait <= RECONCILE_MS) { scheduler.mainDelayed(wait) { reconcileWhenQuiet() }; return }
        reconcileArmed = false
        reconcile()
    }

    /**
     * Typing has paused. Cursor reports we still wait for will not come (some apps never send them, and a field that
     * refuses a character has nothing to report), and left in place they would swallow a real cursor move to the same
     * spot later. The word itself is compared with the field, in case an edit was refused.
     */
    private fun reconcile() {
        expected.clear()
        if (pendingGlide != 0 || emojiSearch || selActive || !trackWord) return
        val before = readBefore(60) ?: return
        val hadWord = word.toString()
        val hadPrev = prevWord
        val hadStart = atSentenceStart
        val wasInside = insideWord
        applyRead(before)
        insideWord = wordFollows()
        if (word.toString() != hadWord) {
            autoCapital = false
            undo = null
            glideFix = null
            lastResult = null
            refreshShift()
            updateSuggestions()
        } else if (prevWord != hadPrev || atSentenceStart != hadStart || insideWord != wasInside) {
            updateSuggestions()
        }
    }

    // ------------------------------------------------------------------ shift

    private fun setShift(state: Int, auto: Boolean = false) {
        autoShift = auto
        tappedShiftKept = false
        shift = state
        ui.setShift(state)
    }

    /** A capital was typed: a single shift is used up, unless a finger is still holding the key. */
    private fun consumeShift() {
        if (shift == Shift.ONCE && !shiftHeld) setShift(Shift.OFF)
    }

    /** Auto-capital: shift turns on at the start of a sentence unless caps lock is on or shift is being held. */
    private fun refreshShift() {
        if (shift == Shift.LOCK || shiftHeld || !field.autoCap) return
        val want = editor.capsMode() != 0 || (field.capSentences && atSentenceBoundary())
        setShift(if (want) Shift.ONCE else Shift.OFF, auto = want)
    }

    /**
     * Our own answer to "is this the start of a sentence?", used when the app's cap-mode answer is missing. A read
     * that fails proves nothing, so it never counts as a start; position zero always does.
     */
    private fun atSentenceBoundary(): Boolean {
        if (cursor == 0 && !selActive) return true
        val read = readBefore(8) ?: return false
        // Spanish opens a question or an exclamation with its own mark: the capital comes after it, where a sentence starts.
        val before = if (read.isNotEmpty() && read.last() in INVERTED_MARKS) read.dropLast(1) else read
        if (before.isEmpty() || before.last() == '\n') return true
        var i = before.length
        while (i > 0 && before[i - 1] == ' ') i--
        return i in 1 until before.length && before[i - 1] in SENTENCE_END
    }

    // ------------------------------------------------------------------ suggestion bar

    private fun updateSuggestions() {
        val seq = ++suggestSeq // whatever is still being looked up is out of date from here on
        if (emojiSearch) return
        val code = shortcodeQuery()
        if (code != null) { offerShortcode(code, seq); return }
        if (!field.suggest) { clearBar(); return }
        val typed = word.toString()
        // A number or a bare symbol is not a word: there is nothing to suggest, and no reason to show it back in quotes.
        if (typed.isNotEmpty() && typed.none { it.isLetter() }) { clearBar(); return }
        // Inside a word the bar would complete only the part before the cursor, and a tap would split the word.
        if (typed.isNotEmpty() && insideWord) { clearBar(); return }
        val prev = prevWord
        val start = atSentenceStart || (autoCapital && typed.isNotEmpty())
        scheduler.background {
            if (seq != suggestSeq) return@background
            // Asked for here, not when the key was pressed: after a language switch the new language answers.
            val r = try { suggester()?.suggest(typed, prev, start) } catch (e: Exception) { null }
            scheduler.main {
                if (seq == suggestSeq && !glideActive && !emojiSearch && word.toString() == typed) {
                    if (r == null) clearBar() else { lastResult = r; publish(r) }
                }
            }
        }
    }

    private fun clearSlots() {
        slotTexts.fill(null)
        altSlot.fill(false)
        literalSlot = -1
        literalLearns = false
        verbatimSlot = -1
        emojiSlot = -1
        shortcodeShown = false
    }

    /** A copied text for the left slot of the bar, as one short line; null when none is on offer right now. */
    private fun clipOffer(): String? {
        val text = clip ?: return null
        val allowed = if (clipCode) field.codeChip else field.clipboard
        if (!allowed || clock() >= clipUntil || emojiSearch || glideFix != null || word.isNotEmpty()) return null
        if (clipCode) return CODE_LABEL
        val line = text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        return if (line.length > CLIP_LABEL_MAX) line.take(CLIP_LABEL_MAX) else line
    }

    /**
     * What the phone's clipboard holds now: [text] (or a picture, [image]) stays on offer for [ttlMs], or goes when null.
     * [code]: [text] is a one-time code an app marked sensitive; the bar offers "Paste code" and the digits stay unseen.
     */
    fun setClip(text: String?, ttlMs: Long, image: Boolean = false, code: Boolean = false) {
        clip = text?.takeIf { it.isNotBlank() }
        clipImage = image && clip != null
        clipCode = code && clip != null && !clipImage
        clipUntil = clock() + ttlMs
        ui.setClip(clipOffer(), clipImage, clipCode)
    }

    /** The pill was held: stop offering this copy. */
    fun dismissClip() {
        clip = null
        clipImage = false
        clipCode = false
        ui.setClip(null)
    }

    /** The pill was tapped: the copied text goes in. False when there was nothing on offer. */
    fun onPaste(): Boolean {
        if (hold { onPaste() }) return true
        val text = clip?.takeIf { clipOffer() != null } ?: return false
        if (clipImage) {
            if (!editor.pasteImage()) return false
            clip = null
            clipImage = false
            clipCode = false
            ui.setClip(null)
            return true
        }
        paste(text)
        return true
    }

    /** A clip picked on the clipboard page goes in just as the pill's text does, and is left exactly as pasted. */
    fun pasteClip(text: String): Boolean {
        if (hold { pasteClip(text) }) return true
        if (text.isEmpty()) return false
        paste(text)
        return true
    }

    private fun paste(text: String) {
        needsStartupCheck = false
        undo = null
        glideFix = null
        lastKeyWasSpace = false
        flushPhantom()
        spaceAfterPick = false
        commit(text)
        if (!clipImage && clip == text) { clip = null; clipCode = false } // the pill no longer offers what was just typed
        // A pasted text is whole: nothing of it is a word still being typed. The check that reads the field once typing
        // pauses would find its last word at the cursor and take it for one, so that word is left exactly as pasted.
        word.clear()
        prevWord = null
        atSentenceStart = false
        keepAsTyped = SmartPunctuation.straighten(text.takeLastWhile(::isTokenChar)).takeIf { it.isNotEmpty() }
        refreshShift()
        updateSuggestions()
    }

    private fun clearBar() {
        clearSlots()
        ui.setClip(clipOffer(), clipImage, clipCode)
        ui.setSuggestions(null, null, null, false)
    }

    /**
     * The centre is bold only when a space will really put it in place of the word: then the left slot keeps the word
     * as typed. Otherwise the bar only offers, and nothing is bold.
     */
    private fun publish(r: Result) {
        clearSlots()
        val items = r.items
        val typed = r.typed
        val fix = if (typed.isEmpty()) null else phraseFix(typed) ?: correctionFix(typed, r)
        val alts = glideFix?.alts
        when {
            typed.isEmpty() && !alts.isNullOrEmpty() -> {
                // Right after a glide: its other readings sit left and right and replace the word when tapped.
                slotTexts[0] = alts[0]; altSlot[0] = true
                slotTexts[1] = items.getOrNull(0)?.let { withShift(it) }
                if (alts.size > 1) { slotTexts[2] = alts[1]; altSlot[2] = true } else slotTexts[2] = items.getOrNull(1)?.let { withShift(it) }
            }
            // The copied text takes the right-most slot, and the two best guesses keep the places they always have.
            typed.isEmpty() && clipOffer() != null -> for (i in 0..1) slotTexts[i] = items.getOrNull(i)?.let { withShift(it) }
            typed.isEmpty() -> for (i in 0..2) slotTexts[i] = items.getOrNull(i)?.let { withShift(it) }
            fix != null -> {
                val tail = typed.substring(typed.trimEnd('\'').length)
                val text = fix.text + tail
                slotTexts[0] = typed; literalSlot = 0; literalLearns = !fix.phrase && !r.typedValid
                slotTexts[1] = text
                if (fix.phrase) verbatimSlot = 1
                slotTexts[2] = items.firstOrNull { !it.equals(text, true) && !it.equals(fix.text, true) && !it.equals(typed, true) }
            }
            !r.typedValid && items.isEmpty() -> { slotTexts[1] = typed; literalSlot = 1; literalLearns = true }
            !r.typedValid -> {
                slotTexts[0] = typed; literalSlot = 0; literalLearns = true
                slotTexts[1] = items[0]; slotTexts[2] = items.getOrNull(1)
            }
            else -> { slotTexts[1] = items.getOrNull(0); slotTexts[0] = items.getOrNull(1); slotTexts[2] = items.getOrNull(2) }
        }
        offerEmoji(typed, fix?.text)
        ui.setClip(if (typed.isEmpty()) clipOffer() else null, clipImage, clipCode)
        fun shown(i: Int): String? = slotTexts[i]?.let {
            when (i) {
                emojiSlot -> it
                literalSlot -> SmartPunctuation.quote(display(it), lang().quotes)
                verbatimSlot -> it
                else -> display(it)
            }
        }
        ui.setSuggestions(shown(0), shown(1), shown(2), fix != null)
    }

    /**
     * What follows a colon that opens a shortcode (":smi" gives "smi"), or null when none is being typed: the switch is
     * off, the word is still short, or the field does not show a colon that opens it (10:30, http://x, a:b).
     */
    private fun shortcodeQuery(): String? {
        if (!colonHint || !field.emojiShortcode || !trackWord || glideActive || glideFix != null || selActive || insideWord) return null
        val typed = word.toString()
        if (typed.length < SHORTCODE_MIN || !typed.all { it.isLetterOrDigit() || it == '_' }) return null
        val read = readBefore(typed.length + 2) ?: return null
        val opens = read.endsWith(":$typed") &&
            (read.length == typed.length + 1 || read[0].isWhitespace() || read[0] in OPENERS)
        if (!opens) colonHint = false
        return typed.takeIf { opens }
    }

    /** A colon about to be typed opens a shortcode at the start of the field, after a space or after an opening bracket. */
    private fun colonMayOpen(): Boolean {
        val left = readBefore(1) ?: return false
        if (left.isEmpty()) return cursor == 0
        return left[0].isWhitespace() || left[0] in OPENERS
    }

    /** The bar shows the three best emoji for [code], the best in the middle, in place of the word guesses. */
    private fun offerShortcode(code: String, seq: Int) {
        val index = emoji()
        if (index == null) { clearBar(); return }
        scheduler.background {
            if (seq != suggestSeq) return@background
            val found = index.shortcode(code, SHORTCODE_MATCHES).map { it.char }
            scheduler.main {
                if (seq != suggestSeq || emojiSearch || word.toString() != code) return@main
                Trace.event { "shortcode offered matches=${found.size} length=${code.length}" }
                if (found.isEmpty()) { clearBar(); return@main }
                clearSlots()
                shortcodeShown = true
                slotTexts[1] = found[0]
                slotTexts[0] = found.getOrNull(1)
                slotTexts[2] = found.getOrNull(2)
                ui.setClip(null)
                ui.setSuggestions(slotTexts[0], slotTexts[1], slotTexts[2], false)
            }
        }
    }

    /** The closing colon of ":fire:" is typed: when it names an emoji exactly the emoji takes its place. False when not. */
    private fun closeShortcode(): Boolean {
        val code = shortcodeQuery() ?: return false
        val e = emoji()?.exact(code)
        Trace.event { "shortcode closing colon length=${code.length} exact=${e != null}" }
        if (e == null) return false
        pickBarEmoji(e.char, colon = true)
        lettersAgain("shortcode closed") // the colon was typed on the numbers page; the shortcode is done, so the letters come back
        return true
    }

    /** The right slot shows the emoji a typed word names, never over the quoted word or the one space will commit. */
    private fun offerEmoji(typed: String, corrected: String?) {
        // Emoji are found by their English names, so only English typing gets them.
        if (!field.emojiSuggest || !lang().english || typed.isEmpty() || glideFix != null || altSlot[2] || literalSlot == 2 || verbatimSlot == 2) return
        val index = emoji() ?: return
        val e = (corrected?.let(index::forWord) ?: index.forWord(typed)) ?: return
        slotTexts[2] = e.char
        emojiSlot = 2
    }

    /** The emoji in the bar was tapped: it takes the place of the word (and the colon of a shortcode), with a space after it. */
    private fun pickBarEmoji(e: String, colon: Boolean = false) {
        val replaced = if (colon) ":$word" else word.toString()
        if (replaced.isNotEmpty() && !wordInField(replaced)) {
            Trace.event { "bar emoji tap ignored: the word is not before the cursor any more (shortcode=$colon)" }
            reread()
            return
        }
        undo = null
        lastKeyWasSpace = false
        flushPhantom()
        editor.batch {
            if (replaced.isNotEmpty()) deleteBefore(replaced.length)
            commitWord(e, " ")
        }
        word.clear()
        colonHint = false
        prevWord = null
        atSentenceStart = false
        spaceAfterPick = true
        emojiPicked(e)
        refreshShift()
        updateSuggestions()
    }

    // ------------------------------------------------------------------ glide typing

    /** The finger is sliding across the letters: show the best guesses so far. */
    fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) {
        if (emojiSearch || !field.glide) return
        glideActive = true
        val seq = ++progressSeq
        val px = xs.copyOf(n)
        val py = ys.copyOf(n)
        val g = geo.copy()
        val prev = prevWord
        scheduler.background {
            // A newer path, or the lift, has replaced this one while it waited: on a slow phone these pile up, and
            // matching them all would keep the finished word waiting.
            if (seq != progressSeq) return@background
            val r = try { glide()?.match(px, py, px.size, g, prev) } catch (e: Exception) { null } ?: return@background
            scheduler.main {
                if (seq == progressSeq && glideActive && r.isNotEmpty() && field.suggest) {
                    clearSlots()
                    fun shown(w: String?) = w?.let { display(withShift(it)) }
                    ui.setSuggestions(shown(r.getOrNull(1)), shown(r[0]), shown(r.getOrNull(2)), true)
                }
            }
        }
    }

    /** The finger lifted: type the best match followed by a space. */
    fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) {
        // The view reuses its arrays, and this may have to wait behind an earlier glide: take copies now.
        glideEnd(xs.copyOf(n), ys.copyOf(n), geo.copy())
    }

    private fun glideEnd(px: FloatArray, py: FloatArray, g: GlideGeometry) {
        if (hold { glideEnd(px, py, g) }) return
        needsStartupCheck = false
        glideActive = false
        progressSeq++
        glideFix = null
        if (emojiSearch || !field.glide) { updateSuggestions(); return }
        val id = ++glideIds
        pendingGlide = id
        // A word still being typed is finished first, so it is what the glided word follows.
        val prev = if (word.isNotEmpty()) lower(word.toString()) else prevWord
        matchGlide(id, px, py, g, prev)
        // Keys are waiting on this. If the worker never answers, or the engine never loads, let them through without the word.
        scheduler.mainDelayed(GLIDE_TIMEOUT_MS) { glideDone(id, emptyList()) }
    }

    private fun matchGlide(id: Int, px: FloatArray, py: FloatArray, g: GlideGeometry, prev: String?) {
        scheduler.background {
            val r = try {
                val matcher = glide()
                if (matcher == null) {
                    scheduler.main { waitForGlideEngine(id) { matchGlide(id, px, py, g, prev) } }
                    return@background
                }
                matcher.match(px, py, px.size, g, prev)
            } catch (e: Exception) { null } ?: emptyList()
            scheduler.main { glideDone(id, r) }
        }
    }

    /** The pending glide [id] found no engine: [retry] runs when one is ready. */
    private fun waitForGlideEngine(id: Int, retry: () -> Unit) {
        if (id != pendingGlide) return
        // The engine may have arrived between the worker's look and now, and its ready call is already past.
        val arrived = try { glide() != null } catch (e: Exception) { false }
        if (arrived) retry() else glideWaiting = retry
    }

    private fun glideDone(id: Int, results: List<String>) {
        if (id != pendingGlide) return
        pendingGlide = 0
        glideWaiting = null
        commitGlide(results)
        while (held.isNotEmpty() && pendingGlide == 0) held.removeFirst()()
    }

    /** A second finger came down or the gesture was interrupted. A word already on its way is not affected. */
    fun onGlideCancel() {
        progressSeq++
        glideActive = false
        updateSuggestions()
    }

    private fun commitGlide(results: List<String>) {
        if (results.isEmpty()) { updateSuggestions(); return }
        flushPhantom()
        if (word.isNotEmpty()) boundary(" ")
        // After a comma, a full stop or an emoji there is no space yet, and a glided word must not stick to them.
        val spaces = field.glideSpaces
        val lead = if (spaces && needsSpaceBeforeWord()) " " else ""
        val tail = if (spaces) " " else ""
        val text = withShift(results[0])
        val alts = results.drop(1).take(2).map { withShift(it) }
        lastKeyWasSpace = false
        commitWord("$lead${display(text)}", tail)
        consumeShift()
        notePair(text)
        word.clear()
        keepAsTyped = null
        prevWord = lower(text)
        atSentenceStart = false
        spaceAfterPick = spaces
        glideFix = if (alts.isEmpty()) null else GlideFix(lead, text, alts, tail)
        setGlideUndo(lead, text, tail)
        updateSuggestions()
    }

    /** Delete takes back the word and the spaces the glide added around it, unless the user wants one letter at a time. */
    private fun setGlideUndo(lead: String, text: String, tail: String) {
        undo = if (field.glideDeleteByWord) Undo("", lead + display(text), tail) else null
    }

    /** One of the other readings of the last glide was tapped: it takes the word's place, and the word becomes a reading. */
    private fun replaceGlide(alt: String) {
        val g = glideFix ?: return
        glideFix = null
        if (!fieldEndsWith("${g.lead}${g.text}${g.tail}")) { undo = null; reread(); return }
        editor.batch {
            deleteBefore(g.lead.length + g.text.length + g.tail.length)
            commitWord("${g.lead}${display(alt)}", g.tail)
        }
        word.clear()
        prevWord = lower(alt)
        atSentenceStart = false
        lastKeyWasSpace = false
        spaceAfterPick = g.tail.isNotEmpty()
        glideFix = GlideFix(g.lead, alt, (listOf(g.text) + g.alts.filter { it != alt }).take(2), g.tail)
        setGlideUndo(g.lead, alt, g.tail)
        updateSuggestions()
    }

    /** A whole word about to be typed (a glide, a tapped guess) would stick to what stands before the cursor. */
    private fun needsSpaceBeforeWord(): Boolean {
        val read = before(2)
        if (read.isEmpty()) return false
        val c = read.last()
        // A straight quote opens or closes. It opens at the start of the field and after a space or an opening
        // bracket or quote; anywhere else ("Hello"| or the dogs'|) it closed something, and the word needs its space.
        if (c in STRAIGHT_QUOTES) return read.length > 1 && !read[0].isWhitespace() && read[0] !in OPENERS
        return !c.isWhitespace() && c !in NO_SPACE_BEFORE
    }

    // ------------------------------------------------------------------ emoji

    /** The search box on the emoji page was tapped (or closed). */
    fun onEmojiSearch(active: Boolean) {
        if (active) {
            emojiSearch = true
            emojiQuery.setLength(0)
            refreshEmojiSearch()
        } else leaveEmojiSearch()
    }

    /** An emoji was picked from the grid. */
    fun onEmoji(text: String) {
        if (hold { onEmoji(text) }) return
        needsStartupCheck = false
        undo = null
        glideFix = null
        lastKeyWasSpace = false
        flushPhantom()
        spaceAfterPick = false
        boundary(text)
    }

    /** A match from the search bar was tapped. Returns the emoji inserted, so it can be added to the recents. */
    fun onEmojiResult(index: Int): String? {
        val e = emojiResults.getOrNull(index) ?: return null
        onEmoji(e)
        return e
    }

    private fun searchType(text: String) {
        emojiQuery.append(text.lowercase())
        refreshEmojiSearch()
    }

    private fun refreshEmojiSearch() {
        emojiResults = if (emojiQuery.isBlank()) recentEmoji().take(SEARCH_RESULTS)
        else emoji()?.search(emojiQuery.toString(), SEARCH_RESULTS)?.map { it.char } ?: emptyList()
        ui.setEmojiSearch(true, emojiQuery.toString(), emojiResults)
    }

    private fun clearEmojiSearch() {
        emojiSearch = false
        emojiQuery.setLength(0)
        emojiResults = emptyList()
    }

    private fun leaveEmojiSearch() {
        val wasActive = emojiSearch
        clearEmojiSearch()
        ui.setEmojiSearch(false, "", emptyList())
        if (wasActive) updateSuggestions()
    }

    private companion object {
        /** Auto-capital looks past these: before a word, as in (Hello, and after a sentence end. */
        const val QUOTES_AND_BRACKETS = "\"'“”‘’„‚«»()[]{}"
        const val DOUBLE_SPACE_MS = 500L
        const val DOUBLE_TAP_MS = 350L
        const val STARTUP_RECHECK_MS = 150L
        const val RECONCILE_MS = 400L
        const val KEY_EVENT_SETTLE_MS = 100L
        const val GLIDE_TIMEOUT_MS = 2000L
        const val MAX_EXPECTED = 32
        const val MAX_HELD = 64
        /** Characters read per cursor step, enough for the longest emoji sequence. */
        const val CLUSTER_MAX = 16
        /** The furthest cursor position that is checked by reading everything before it. */
        const val VERIFY_CURSOR_MAX = 4000
        const val CLIP_LABEL_MAX = 60
        const val CODE_LABEL = "Paste code"
        /** How far back the field is read to find the word being typed and what comes before it. */
        const val READ_BACK = 60
        /** Letters after a colon before the bar offers emoji for it, and how many it offers. */
        const val SHORTCODE_MIN = 2
        const val SHORTCODE_MATCHES = 3
        /** Matches the emoji search keeps; the bar scrolls through them. */
        const val SEARCH_RESULTS = 40
        /** How far back a delete swipe can reach, in characters. */
        const val REACH_LOOKBACK = 2000
        const val SENTENCE_END = ".!?"
        const val INVERTED_MARKS = "¿¡"
        const val SMART_SPACE_CHARS = ".,!?;:"
        /** Brackets and quotes that open: a word follows them directly, and so does a straight quote that opens in turn. */
        const val OPENERS = "([{<“‘«„¿¡"
        /** Characters a word follows directly, with no space between. */
        const val NO_SPACE_BEFORE = "$OPENERS-/@#$"
        /** Opening or closing, decided by what stands before them. */
        const val STRAIGHT_QUOTES = "\"'"
    }
}
