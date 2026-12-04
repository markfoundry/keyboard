package com.markfoundry.keyboard.ime

import com.markfoundry.keyboard.engine.Emoji
import com.markfoundry.keyboard.engine.EmojiIndex
import com.markfoundry.keyboard.engine.GlideGeometry
import com.markfoundry.keyboard.engine.GlideMatcher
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
 * Everything here runs on the main thread; only lookups are handed to [Scheduler.background].
 */
class InputController(
    private val editor: Editor,
    private val ui: KeyboardUi,
    private val suggester: () -> Suggester?,
    private val glide: () -> GlideMatcher?,
    private val emoji: () -> EmojiIndex?,
    private val user: UserWords,
    private val scheduler: Scheduler,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val replacements: TextReplacements = TextReplacements(null),
) {
    /**
     * What Delete puts back. [punct] is a smart punctuation change, which swaps characters and leaves the word alone.
     * [learn] is false for a text replacement: taking one back says nothing about whether the shortcut is a word.
     */
    private class Undo(
        val original: String, val replacement: String, val boundary: String, val punct: Boolean = false, val learn: Boolean = true,
    )

    private var field = FieldConfig.PLAIN
    var shift = Shift.OFF
        private set

    private val word = StringBuilder()
    private var prevWord: String? = null
    private var atSentenceStart = false
    private var undo: Undo? = null
    private var keepAsTyped: String? = null
    private var lastResult: Result? = null
    private var lastSpaceAt = 0L
    private var lastKeyWasSpace = false
    private var lastShiftTapAt = 0L
    private var spaceAfterPick = false
    private var needsStartupCheck = false

    // Where we believe the cursor is. Updates from the app that match an edit we just made are ours; anything else
    // means the user moved the cursor (or the app changed the text) and the word must be re-read.
    private var cursor = -1
    private var selStart = -1
    private var selActive = false
    private val expected = ArrayDeque<Int>()

    private val slotTexts = arrayOfNulls<String>(3)
    private var literalSlot = -1

    private var glideSeq = 0
    private var glideActive = false

    private var emojiSearch = false
    private val emojiQuery = StringBuilder()
    private var emojiResults: List<Emoji> = emptyList()

    private val trackWord get() = field.suggest || field.autocorrect || (field.textReplace && !replacements.isEmpty)

    // ------------------------------------------------------------------ lifecycle

    /**
     * [restarting] is the same field coming back (apps do this constantly): an open emoji search stays open and caps
     * lock stays on. A new field drops the search silently, because the view resets its own page, and with it the search, when it changes field.
     */
    fun startInput(config: FieldConfig, selStart: Int, selEnd: Int, restarting: Boolean = false) {
        field = config
        word.clear()
        undo = null
        keepAsTyped = null
        lastResult = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        glideSeq++
        glideActive = false
        expected.clear()
        cursor = if (selStart >= 0 && selEnd >= 0) selStart else -1
        this.selStart = minOf(selStart, selEnd)
        selActive = selStart >= 0 && selEnd >= 0 && selStart != selEnd
        if (!restarting) clearEmojiSearch()
        if (!(restarting && shift == Shift.LOCK)) setShift(Shift.OFF) // caps lock outlives an app restarting input mid-word
        resync()
        refreshShift()
        updateSuggestions()
        // The app's text connection may not be ready yet when a field opens (seen on Samsung / Android 17), in which
        // case the reads above came back empty. Look again once the first update arrives or a moment later.
        needsStartupCheck = true
        scheduler.mainDelayed(STARTUP_RECHECK_MS) { startupCheck() }
    }

    private fun startupCheck() {
        if (!needsStartupCheck) return
        needsStartupCheck = false
        resync()
        refreshShift()
        updateSuggestions()
    }

    fun finishInput() {
        scheduler.background { user.save() }
    }

    /**
     * The keyboard view was made again (rotation, dark mode) and knows nothing: an open emoji search is dropped, and
     * shift and the suggestions are sent to it again.
     */
    fun onNewView() {
        clearEmojiSearch()
        ui.setShift(shift)
        updateSuggestions()
    }

    /** The dictionary finished loading after the field was already open. */
    fun onEngineReady() = updateSuggestions()

    /** The app told us where the cursor is. */
    fun onUpdateSelection(newStart: Int, newEnd: Int) {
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
        cursor = newStart
        selStart = minOf(newStart, newEnd)
        selActive = newStart != newEnd
        undo = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        resync()
        refreshShift()
        updateSuggestions()
    }

    // ------------------------------------------------------------------ keys

    fun onText(raw: String) {
        needsStartupCheck = false
        if (emojiSearch) { searchType(raw); return }
        val smart = spaceAfterPick
        spaceAfterPick = false
        val text = if (shift != Shift.OFF && raw.length == 1) raw.uppercase() else raw // ".com" stays as it is
        lastKeyWasSpace = false
        val edit = if (field.smartPunct && SmartPunctuation.handles(text)) SmartPunctuation.convert(text, editor.textBefore(2)) else null
        if (!trackWord) {
            if (edit != null && edit.delete > 0) deleteBefore(edit.delete)
            commit(edit?.text ?: text)
            undo = edit?.let(::punctUndo)
            if (shift == Shift.ONCE) setShift(Shift.OFF)
            return
        }
        if (isWordPart(text)) {
            word.append(SmartPunctuation.straighten(text))
            commit(edit?.text ?: text)
            undo = edit?.let(::punctUndo)
            if (shift == Shift.ONCE) setShift(Shift.OFF)
            updateSuggestions()
        } else {
            boundary(text, smart, edit)
        }
    }

    fun onSpace() {
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) { emojiQuery.append(' '); refreshEmojiSearch(); return }
        val now = clock()
        if (field.doubleSpace && lastKeyWasSpace && now - lastSpaceAt < DOUBLE_SPACE_MS && word.isEmpty()) {
            val before = editor.textBefore(2)
            if (before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || before[0] in ")]}\"'”’")) {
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
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) { leaveEmojiSearch(); return }
        lastKeyWasSpace = false
        finishWord("")
        undo = null
        word.clear()
        if (field.action != 0) editor.action(field.action)
        else {
            editor.enter()
            if (cursor >= 0) own((if (selActive) selStart else cursor) + 1)
        }
        prevWord = null
        atSentenceStart = true
        refreshShift()
        updateSuggestions()
    }

    fun onShift() {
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

    fun onDelete(byWord: Boolean) {
        needsStartupCheck = false
        spaceAfterPick = false
        if (emojiSearch) {
            if (emojiQuery.isEmpty()) leaveEmojiSearch() else { emojiQuery.setLength(emojiQuery.length - 1); refreshEmojiSearch() }
            return
        }
        lastKeyWasSpace = false
        val u = undo
        if (u != null && !byWord) { revert(u); return }
        undo = null
        if (byWord) { deleteWord(); return }
        val hadWord = word.isNotEmpty()
        editor.backspace()
        if (cursor >= 0) own(if (selActive) selStart else maxOf(0, cursor - 1))
        if (hadWord) word.setLength(word.length - 1) else resync()
        if (word.isEmpty()) refreshShift()
        updateSuggestions()
    }

    fun onCursorMove(steps: Int) {
        undo = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        editor.moveCursor(steps)
    }

    fun onSuggestion(slot: Int) {
        val picked = slotTexts.getOrNull(slot) ?: return
        needsStartupCheck = false
        val typed = word.toString()
        undo = null
        lastKeyWasSpace = false
        if (field.learn && slot == literalSlot && isLearnable(typed)) user.learn(typed.lowercase(), 2)
        val text = if (typed.isEmpty()) withShift(picked) else picked
        editor.batch {
            if (word.isNotEmpty()) deleteBefore(word.length)
            commit("${display(text)} ")
        }
        if (typed.isEmpty() && shift == Shift.ONCE) setShift(Shift.OFF)
        word.clear()
        prevWord = text.lowercase()
        atSentenceStart = false
        spaceAfterPick = true
        updateSuggestions()
    }

    // ------------------------------------------------------------------ word handling

    private fun isWordPart(text: String) =
        text.isNotEmpty() && (text.all { it.isLetter() } || (text.length == 1 && SmartPunctuation.isApostrophe(text[0]) && word.isNotEmpty()))

    private fun punctUndo(e: SmartPunctuation.Edit) = Undo(e.straight, e.text, "", punct = true)

    /** A word as it goes into the field: curly apostrophes when smart punctuation is on. Lookups keep straight ones. */
    private fun display(w: String) = if (field.smartPunct) SmartPunctuation.curl(w) else w

    private fun isLearnable(w: String) =
        w.length >= 2 && w.all { it.isLetter() || it == '\'' } && !w.endsWith("'")

    private fun withShift(text: String) = when (shift) {
        Shift.ONCE -> text.replaceFirstChar { it.uppercaseChar() }
        Shift.LOCK -> text.uppercase()
        else -> text
    }

    /**
     * A space, punctuation or digit: finish the current word (autocorrect), then insert the character, or what smart
     * punctuation turns it into ([edit]).
     */
    private fun boundary(text: String, smartSpace: Boolean = false, edit: SmartPunctuation.Edit? = null) {
        if (smartSpace && text.length == 1 && text[0] in SMART_SPACE_CHARS && word.isEmpty() && editor.textBefore(1) == " ") {
            deleteBefore(1)
        }
        if (edit != null && edit.delete > 0) deleteBefore(edit.delete) // "--" and "..." follow no word, so none is pending
        val finished = finishWord(edit?.text ?: text)
        // Undoing an autocorrect wins; otherwise Delete takes the punctuation back to what was typed.
        if (edit != null && undo == null) undo = punctUndo(edit)
        word.clear()
        keepAsTyped = null
        when {
            text == " " -> if (finished.isNotEmpty()) { prevWord = finished.substringAfterLast(' ').lowercase(); atSentenceStart = false }
            text.length == 1 && text[0] in SENTENCE_END -> { prevWord = null; atSentenceStart = true }
            else -> { prevWord = null; atSentenceStart = false }
        }
        refreshShift()
        updateSuggestions()
    }

    /** Applies autocorrect and learning to the word being typed and inserts [boundary] after it. Returns the final word. */
    private fun finishWord(boundary: String): String {
        val typed = word.toString()
        if (typed.isEmpty()) {
            undo = null
            if (boundary.isNotEmpty()) commit(boundary)
            return ""
        }
        // A trailing apostrophe closes a quote ('yo'): look the word up without it and keep it after the word.
        val core = typed.trimEnd('\'')
        val tail = typed.substring(core.length)
        // The user's own shortcuts come before autocorrect, and the phrase goes in exactly as they wrote it.
        val phrase = if (field.textReplace && typed != keepAsTyped && core.isNotEmpty()) {
            replacements.lookup(core)?.let { if (core[0].isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
        } else null
        val s = suggester()
        val result = if (phrase == null && s != null && core.isNotEmpty() && (field.autocorrect || field.learn)) {
            lastResult?.takeIf { it.typed == core } ?: s.suggest(core, prevWord, atSentenceStart)
        } else null
        var replacement: String? = phrase
        if (phrase == null && field.autocorrect && typed != keepAsTyped && core.isNotEmpty()) {
            replacement = result?.autocorrect
            // Two words run together ("helloworld"): the engine proposes a split only when no single word fits as well.
            if (replacement == null) result?.split?.let { (a, b) ->
                replacement = "$a $b".let { if (core[0].isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
            }
            if (replacement == null) Suggester.fixStandaloneI(core).let { if (it != core) replacement = it }
        }
        if (field.learn && result != null && !result.typedValid && replacement == null && isLearnable(core)) {
            user.learn(core.lowercase())
        }
        val fix = replacement?.let { it + tail }
        val shown = if (phrase != null) phrase + display(tail) else fix?.let(::display)
        editor.batch {
            if (shown != null) { deleteBefore(typed.length); commit(shown + boundary) }
            else if (boundary.isNotEmpty()) commit(boundary)
        }
        undo = if (shown != null && boundary.isNotEmpty()) Undo(typed, shown, boundary, learn = phrase == null) else null
        return fix ?: typed
    }

    /** Delete right after an autocorrect (or a glided word) puts things back, and the keyboard learns the user meant it. */
    private fun revert(u: Undo) {
        undo = null
        editor.batch {
            deleteBefore(u.replacement.length + u.boundary.length)
            if (u.original.isNotEmpty()) commit(if (u.punct) u.original else display(u.original))
        }
        word.clear()
        if (u.punct) {
            resync()
        } else if (u.original.isNotEmpty()) {
            word.append(u.original)
            keepAsTyped = u.original
            if (u.learn && field.learn && isLearnable(u.original) && suggester()?.suggest(u.original)?.typedValid == false) {
                user.learn(u.original.lowercase(), 2)
            }
        } else {
            resync()
        }
        updateSuggestions()
    }

    private fun deleteWord() {
        val before = editor.textBefore(48)
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        if (i < before.length && before[i].isLowSurrogate()) i++ // the look back began in the middle of an emoji
        val n = (before.length - i).coerceAtLeast(1)
        deleteBefore(n)
        word.clear()
        resync()
        refreshShift()
        updateSuggestions()
    }

    /** Re-reads the word under the cursor, and what came before it, from the field. Skipped where we never look. */
    private fun resync() {
        word.clear()
        prevWord = null
        atSentenceStart = false
        if (selActive || !trackWord) return
        val before = editor.textBefore(60)
        var i = before.length
        while (i > 0 && isWordChar(before, i - 1)) i--
        word.append(SmartPunctuation.straighten(before.substring(i)))
        parseContext(before.substring(0, i))
    }

    private fun isWordChar(s: String, at: Int) =
        s[at].isLetter() || (SmartPunctuation.isApostrophe(s[at]) && at >= 1 && s[at - 1].isLetter())

    /** [rest] is everything before the current word. */
    private fun parseContext(rest: String) {
        if (rest.isEmpty()) { atSentenceStart = true; return }
        var j = rest.length
        var sawSpace = false
        var sawNewline = false
        while (j > 0 && rest[j - 1].isWhitespace()) {
            if (rest[j - 1] == '\n') sawNewline = true
            sawSpace = true
            j--
        }
        if (j == 0 || sawNewline) { atSentenceStart = true; return }
        if (!sawSpace) return
        if (rest[j - 1] in SENTENCE_END) { atSentenceStart = true; return }
        var k = j
        while (k > 0 && isWordChar(rest, k - 1)) k--
        if (k < j) prevWord = SmartPunctuation.straighten(rest.substring(k, j)).lowercase()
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
    }

    private fun deleteBefore(n: Int) {
        editor.deleteBefore(n)
        if (cursor >= 0) own(cursor - n)
    }

    // ------------------------------------------------------------------ shift

    private fun setShift(state: Int) {
        shift = state
        ui.setShift(state)
    }

    /** Auto-capital: shift turns on at the start of a sentence unless caps lock is on. */
    private fun refreshShift() {
        if (shift == Shift.LOCK || !field.autoCap) return
        val want = editor.capsMode() != 0 || (field.capSentences && atSentenceBoundary())
        setShift(if (want) Shift.ONCE else Shift.OFF)
    }

    /** Our own answer to "is this the start of a sentence?", used when the app's cap-mode answer is missing. */
    private fun atSentenceBoundary(): Boolean {
        val before = editor.textBefore(8)
        if (before.isEmpty() || before.last() == '\n') return true
        var i = before.length
        while (i > 0 && before[i - 1] == ' ') i--
        return i in 1 until before.length && before[i - 1] in SENTENCE_END
    }

    // ------------------------------------------------------------------ suggestion bar

    private fun updateSuggestions() {
        if (emojiSearch) return
        if (!field.suggest) { clearBar(); return }
        val s = suggester()
        if (s == null) { clearBar(); return }
        val typed = word.toString()
        val prev = prevWord
        val start = atSentenceStart
        scheduler.background {
            val r = s.suggest(typed, prev, start)
            scheduler.main { if (!glideActive && !emojiSearch && word.toString() == typed) { lastResult = r; publish(r) } }
        }
    }

    private fun clearBar() {
        slotTexts.fill(null)
        literalSlot = -1
        ui.setSuggestions(null, null, null, false)
    }

    private fun publish(r: Result) {
        slotTexts.fill(null)
        literalSlot = -1
        val items = r.items
        var bold = true
        when {
            r.typed.isEmpty() -> { for (i in 0..2) slotTexts[i] = items.getOrNull(i)?.let { withShift(it) }; bold = false }
            !r.typedValid && items.isEmpty() -> { slotTexts[1] = r.typed; literalSlot = 1 }
            !r.typedValid -> { slotTexts[0] = r.typed; literalSlot = 0; slotTexts[1] = items[0]; slotTexts[2] = items.getOrNull(1) }
            else -> { slotTexts[1] = items[0]; slotTexts[0] = items.getOrNull(1); slotTexts[2] = items.getOrNull(2) }
        }
        fun shown(i: Int): String? = slotTexts[i]?.let { if (i == literalSlot) "“${display(it)}”" else display(it) }
        ui.setSuggestions(shown(0), shown(1), shown(2), bold)
    }

    // ------------------------------------------------------------------ glide typing

    /** The finger is sliding across the letters: show the best guesses so far. */
    fun onGlideProgress(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) {
        val m = glide() ?: return
        if (emojiSearch || !field.glide) return
        glideActive = true
        val seq = ++glideSeq
        val px = xs.copyOf(n)
        val py = ys.copyOf(n)
        val g = GlideGeometry().also { it.copyFrom(geo) }
        val prev = prevWord
        scheduler.background {
            val r = m.match(px, py, n, g, prev)
            scheduler.main {
                if (seq == glideSeq && glideActive && r.isNotEmpty() && field.suggest) {
                    slotTexts.fill(null); literalSlot = -1
                    fun shown(w: String?) = w?.let { display(withShift(it)) }
                    ui.setSuggestions(shown(r.getOrNull(1)), shown(r[0]), shown(r.getOrNull(2)), true)
                }
            }
        }
    }

    /** The finger lifted: type the best match followed by a space. */
    fun onGlideEnd(xs: FloatArray, ys: FloatArray, n: Int, geo: GlideGeometry) {
        needsStartupCheck = false
        glideActive = false
        val m = glide()
        if (m == null || emojiSearch || !field.glide) { updateSuggestions(); return }
        val seq = ++glideSeq
        val px = xs.copyOf(n)
        val py = ys.copyOf(n)
        val g = GlideGeometry().also { it.copyFrom(geo) }
        val prev = prevWord
        scheduler.background {
            val r = m.match(px, py, n, g, prev)
            scheduler.main { if (seq == glideSeq) commitGlide(r) }
        }
    }

    /** A second finger came down or the gesture was interrupted. */
    fun onGlideCancel() {
        glideSeq++
        glideActive = false
        updateSuggestions()
    }

    private fun commitGlide(results: List<String>) {
        if (results.isEmpty()) { updateSuggestions(); return }
        if (word.isNotEmpty()) boundary(" ")
        // After a comma, a full stop or an emoji there is no space yet, and a glided word must not stick to them.
        val lead = if (needsSpaceBeforeGlide()) " " else ""
        val text = withShift(results[0])
        lastKeyWasSpace = false
        commit("$lead${display(text)} ")
        if (shift == Shift.ONCE) setShift(Shift.OFF)
        word.clear()
        keepAsTyped = null
        prevWord = text.lowercase()
        atSentenceStart = false
        spaceAfterPick = true
        updateSuggestions()
        // Delete takes back the word and the space the glide added before it, unless the user wants one letter at a time.
        undo = if (field.glideDeleteByWord) Undo("", lead + text, " ") else null
    }

    private fun needsSpaceBeforeGlide(): Boolean {
        val c = editor.textBefore(1)
        return c.isNotEmpty() && !c[0].isWhitespace() && c[0] !in NO_SPACE_BEFORE
    }

    // ------------------------------------------------------------------ emoji

    /** The search box on the emoji page was tapped (or closed). */
    fun onEmojiSearch(active: Boolean) {
        if (active) {
            emojiSearch = true
            emojiQuery.setLength(0)
            emojiResults = emptyList()
            ui.setEmojiSearch(true, "", emptyList())
        } else leaveEmojiSearch()
    }

    /** An emoji was picked from the grid. */
    fun onEmoji(text: String) {
        needsStartupCheck = false
        undo = null
        lastKeyWasSpace = false
        spaceAfterPick = false
        boundary(text)
    }

    /** A match from the search bar was tapped. Returns the emoji inserted, so it can be added to the recents. */
    fun onEmojiResult(index: Int): String? {
        val e = emojiResults.getOrNull(index) ?: return null
        onEmoji(e.char)
        return e.char
    }

    private fun searchType(text: String) {
        emojiQuery.append(text.lowercase())
        refreshEmojiSearch()
    }

    private fun refreshEmojiSearch() {
        emojiResults = emoji()?.search(emojiQuery.toString(), 8) ?: emptyList()
        ui.setEmojiSearch(true, emojiQuery.toString(), emojiResults.map { it.char })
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
        const val DOUBLE_SPACE_MS = 500L
        const val DOUBLE_TAP_MS = 350L
        const val STARTUP_RECHECK_MS = 150L
        const val MAX_EXPECTED = 32
        const val SENTENCE_END = ".!?"
        const val SMART_SPACE_CHARS = ".,!?;:"
        /** Characters a word follows directly, with no space between. */
        const val NO_SPACE_BEFORE = "([{<\"'“‘«¿¡-/@#$"
    }
}
